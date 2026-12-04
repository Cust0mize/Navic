/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server.local

import android.content.Context
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.oxycblt.musikr.Config
import org.oxycblt.musikr.IndexingProgress
import org.oxycblt.musikr.Interpretation
import org.oxycblt.musikr.LibraryWriter
import org.oxycblt.musikr.Musikr
import org.oxycblt.musikr.Storage
import org.oxycblt.musikr.cache.MutableCache
import org.oxycblt.musikr.covers.chained.MutableChainedCovers
import org.oxycblt.musikr.covers.embedded.CoverIdentifier
import org.oxycblt.musikr.covers.embedded.EmbeddedCovers
import org.oxycblt.musikr.covers.stored.CoverStorage
import org.oxycblt.musikr.covers.stored.MutableStoredCovers
import org.oxycblt.musikr.covers.stored.NoTranscoding
import org.oxycblt.musikr.fs.CombinedFileSystem
import org.oxycblt.musikr.fs.DirectFileSystem
import org.oxycblt.musikr.fs.Location
import org.oxycblt.musikr.fs.saf.SAF
import org.oxycblt.musikr.playlist.db.StoredPlaylists
import org.oxycblt.musikr.tag.interpret.Naming
import org.oxycblt.musikr.tag.interpret.Separators
import paige.navic.core.common.compat.PlatformSupport
import paige.navic.database.dao.SongDao
import paige.navic.domain.model.DomainUser
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.LibraryIndexProgress
import paige.navic.domain.server.LibraryIndexer
import paige.navic.domain.server.MusicProvider
import paige.navic.domain.server.PlayHistoryRecorder
import paige.navic.domain.server.PlaybackStream
import paige.navic.domain.server.RadioServer
import paige.navic.domain.server.ServerException
import paige.navic.domain.server.ServerInfo
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.SyncProgressMessage
import java.io.File

class LocalMusicLibrary(
	private val context: Context,
	folderUris: List<String>,
	private val excludedFolderUris: List<String> = emptyList(),
	private val separators: String = AuthorizationData.LocalFolders.DEFAULT_SEPARATORS,
	private val mutableCache: MutableCache,
	private val storedPlaylists: StoredPlaylists,
	private val libraryWriter: LibraryWriter,
	private val playHistoryRecorder: PlayHistoryRecorder,
	private val songDao: SongDao,
	private val coverDir: File,
	private val radioServer: RadioServer
) : MusicProvider, LibraryIndexer, PlayHistoryRecorder by playHistoryRecorder,
	RadioServer by radioServer {
	private val folderUris = folderUris.distinct()

	override fun index(): Flow<LibraryIndexProgress> = channelFlow {
		send(
			LibraryIndexProgress(
				progress = 0.05f, message = SyncProgressMessage.Indexing
			)
		)

		val config = buildConfig()
		Musikr.new(context, config).run { progress ->
			if (progress is IndexingProgress.Songs && progress.explored > 0) {
				val fraction = (progress.loaded.toFloat() / progress.explored).coerceIn(0f, 1f)

				send(
					LibraryIndexProgress(
						progress = 0.05f + fraction * 0.85f, message = SyncProgressMessage.Indexing
					)
				)
			}
		}

		send(
			LibraryIndexProgress(
				progress = 0.95f, message = SyncProgressMessage.Saved
			)
		)

		send(
			LibraryIndexProgress(
				progress = 1f, message = SyncProgressMessage.Finished
			)
		)
	}.flowOn(Dispatchers.IO)

	private suspend fun buildConfig(): Config {
		val directRoots = if (PlatformSupport.DIRECT_FILE_ACCESS_PREFERRED) {
			folderUris.mapNotNull { value ->
				value.toUri().takeIf { it.scheme == "file" }?.path?.let(::File)
			}
		} else emptyList()

		val directExcludes = if (PlatformSupport.DIRECT_FILE_ACCESS_PREFERRED) {
			excludedFolderUris.mapNotNull { value ->
				value.toUri().takeIf { it.scheme == "file" }?.path?.let(::File)
			}
		} else emptyList()

		val locations = folderUris.mapNotNull { value ->
			val uri = value.toUri()
			if (uri.scheme == "file") null
			else Location.Unopened.from(context, uri).open(context)
		}

		val excludedLocations = excludedFolderUris.mapNotNull { value ->
			val uri = value.toUri()
			if (uri.scheme == "file") null else Location.Unopened.from(context, uri)
		}

		val filesystems = buildList {
			if (directRoots.isNotEmpty()) {
				add(DirectFileSystem.from(directRoots, directExcludes))
			}

			if (locations.isNotEmpty()) {
				add(
					SAF.from(
						context, SAF.Query(
							source = locations,
							exclude = excludedLocations,
							withHidden = false,
							multithread = true
						)
					)
				)
			}
		}

		check(filesystems.isNotEmpty()) {
			"No readable local music folders configured"
		}

		withContext(Dispatchers.IO) {
			coverDir.mkdirs()
		}

		val coverStorage = CoverStorage.at(coverDir)
		val embeddedCovers = EmbeddedCovers(CoverIdentifier.md5())
		val folderCovers = FolderCovers(context)

		val covers = MutableStoredCovers(
			src = MutableChainedCovers(embeddedCovers, folderCovers),
			coverStorage = coverStorage,
			transcoding = NoTranscoding
		)

		return Config(
			fs = if (filesystems.size == 1) {
				filesystems.single()
			} else {
				CombinedFileSystem(filesystems)
			}, storage = Storage(
				cache = mutableCache,
				covers = covers,
				storedPlaylists = storedPlaylists,
				libraryWriter = libraryWriter
			), interpretation = Interpretation(
				naming = Naming.simple(), separators = Separators.from(separators)
			)
		)
	}

	override suspend fun ping() = Unit

	override suspend fun serverInfo(): ServerInfo = ServerInfo(type = ServerType.LOCAL)

	override suspend fun currentUser(): DomainUser = DomainUser(username = "Local library")

	override suspend fun getPlaybackStream(
		id: String, bitrateKbps: Int, format: String?, skipTranscodeDecisions: Boolean
	): PlaybackStream {
		val path = songDao.getSongById(id)?.filePath
			?: throw ServerException("Local song not found: $id")
		return PlaybackStream(path, isTranscode = false)
	}

	override fun getCoverArtUrl(id: String, size: String?): String =
		"content://${context.packageName}.cover-art/$id" + (size?.let { "?size=$it" }.orEmpty())

	override suspend fun getCoverArt(id: String, size: String?): ByteArray =
		withContext(Dispatchers.IO) {
			val coverFile = if (id.startsWith("mcs:")) {
				coverDir.resolve(id.removePrefix("mcs:"))
			} else {
				coverDir.listFiles()?.firstOrNull { it.name.startsWith(id) }
			}

			val bytes =
				coverFile?.takeIf { it.isFile }?.readBytes() ?: return@withContext ByteArray(0)

			val maxSize =
				size?.toIntOrNull()?.coerceIn(MIN_COVER_SIZE, MAX_COVER_SIZE) ?: DEFAULT_COVER_SIZE

			bytes.transcodeCover(maxSize)
		}

	override fun getAvatarUrl(username: String): String? = null

	private companion object {
		const val DEFAULT_COVER_SIZE = 1024
		const val MIN_COVER_SIZE = 128
		const val MAX_COVER_SIZE = 4096
	}
}
