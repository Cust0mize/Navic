/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.room3.concurrent.AtomicInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import paige.navic.core.common.util.Logger
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.ArtistDao
import paige.navic.database.dao.GenreDao
import paige.navic.database.dao.LyricDao
import paige.navic.database.dao.PlaylistDao
import paige.navic.database.dao.RadioDao
import paige.navic.database.dao.SongDao
import paige.navic.database.dao.SyncActionDao
import paige.navic.database.entity.AlbumEntity
import paige.navic.database.entity.ArtistEntity
import paige.navic.database.entity.PlaylistEntity
import paige.navic.database.entity.PlaylistSongCrossRef
import paige.navic.database.entity.SongEntity
import paige.navic.database.mapper.toDomainModel
import paige.navic.database.mapper.toEntity
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.isLocal
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainAlbumListType
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.server.EntitySyncProgress
import paige.navic.domain.server.EntitySyncStatus
import paige.navic.domain.server.MusicServer
import paige.navic.domain.metadata.artist.ArtistMetadataProvider
import paige.navic.domain.server.ServerException
import paige.navic.domain.server.SyncProgressMessage
import paige.navic.domain.server.SyncProgressStatus
import paige.navic.preferences.PreferenceManager
import kotlin.coroutines.cancellation.CancellationException

class DbRepository(
	private val albumDao: AlbumDao,
	private val playlistDao: PlaylistDao,
	private val songDao: SongDao,
	private val genreDao: GenreDao,
	private val artistDao: ArtistDao,
	private val radioDao: RadioDao,
	private val lyricDao: LyricDao,
	private val syncDao: SyncActionDao,
	private val sessionManager: SessionManager,
	private val artistMetadataProvider: ArtistMetadataProvider,
	private val preferenceManager: PreferenceManager
) {
	private val syncWorkerCount = 8
	private val dbChunkSize = 500
	private val songChunkSize = 1500

	private data class LibraryAlbumData(
		val album: AlbumEntity,
		val songs: List<SongEntity>
	)

	private data class PlaylistSyncData(
		val playlistId: String,
		val songs: List<SongEntity>
	)

	private val server: MusicServer
		get() = sessionManager.server
			?: throw ServerException("This operation requires a remote music server")

	private fun progressFlow(
		block: suspend (suspend (SyncProgressStatus) -> Unit) -> Unit
	): Flow<SyncProgressStatus> = channelFlow {
		send(SyncProgressStatus.Idle)

		try {
			block { status -> send(status) }
			send(SyncProgressStatus.Completed)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			send(SyncProgressStatus.Failed(entity = null, throwable = e))
		}
	}

	private suspend fun <T> runDbOp(block: suspend () -> T): Result<T> =
		withContext(Dispatchers.IO) {
			try {
				Result.success(block())
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Result.failure(e)
			}
		}

	private fun mapLibraryAlbum(
		summary: DomainAlbum,
		album: DomainAlbum
	): LibraryAlbumData {
		val albumEntity = album.toEntity(
			artistIdOverride = summary.artistId,
			artistNameOverride = summary.artistName
		)

		val songEntities = album.songs.map { song ->
			song.toEntity(
				artistIdOverride = albumEntity.artistId.takeIf { song.artistId.isBlank() },
				artistNameOverride = albumEntity.artistName.takeIf {
					song.artistName.isNullOrBlank()
				}
			)
		}

		return LibraryAlbumData(album = albumEntity, songs = songEntities)
	}

	private suspend fun fetchLibraryAlbum(summary: DomainAlbum): LibraryAlbumData? {
		val album = try {
			server.getAlbum(summary.id)
		} catch (e: CancellationException) {
			throw e
		} catch (e: SerializationException) {
			Logger.e(
				"DbRepository",
				"Could not deserialize album ${summary.id} (${summary.name}); skipping it",
				e
			)
			return null
		} catch (e: Exception) {
			if (e.message?.contains("DATA_NOT_FOUND") == true) {
				Logger.e(
					"DbRepository",
					"Album ${summary.id} (${summary.name}) not found; skipping it",
					e
				)
				return null
			}
			throw e
		}

		return mapLibraryAlbum(summary, album)
	}

	private suspend fun syncLibraryStream(
		onProgress: suspend (SyncProgressStatus) -> Unit
	): Pair<Set<String>, Set<String>> = coroutineScope {
		val input = Channel<DomainAlbum>(capacity = syncWorkerCount)
		val output = Channel<LibraryAlbumData>(capacity = 1)
		val completedFetches = AtomicInt(0)

		val producer = launch {
			try {
				val pageSize = 500
				var offset = 0

				while (true) {
					val page = server.getAlbums(
						DomainAlbumListType.AlphabeticalByName,
						pageSize,
						offset
					)
					if (page.isEmpty()) break

					page.forEach { input.send(it) }
					if (page.size < pageSize) break
					offset += pageSize
				}
			} finally {
				input.close()
			}
		}

		val workers = List(syncWorkerCount) {
			launch {
				for (summary in input) {
					val albumData = fetchLibraryAlbum(summary)
					if (albumData != null) output.send(albumData)

					val completed = completedFetches.incrementAndGet()
					onProgress(
						SyncProgressStatus.Running(
							entity = EntitySyncStatus.ALBUM,
							message = SyncProgressMessage.Indexing,
							progress = EntitySyncProgress(amount = completed)
						)
					)
				}
			}
		}

		val closer = launch {
			try {
				producer.join()
				workers.joinAll()
			} finally {
				output.close()
			}
		}

		val validAlbumIds = mutableSetOf<String>()
		val validSongIds = mutableSetOf<String>()
		val albumBatch = ArrayList<AlbumEntity>(dbChunkSize)
		val songBatch = ArrayList<SongEntity>(songChunkSize)
		val artistBatch = LinkedHashMap<String, ArtistEntity>()
		var persistedAlbumCount = 0
		var persistedSongCount = 0L

		fun addArtist(artist: ArtistEntity) {
			if (artist.artistId.isNotBlank()) artistBatch[artist.artistId] = artist
		}

		suspend fun flushBatches() {
			if (albumBatch.isEmpty() && songBatch.isEmpty() && artistBatch.isEmpty()) return

			if (albumBatch.isNotEmpty()) albumDao.insertAlbums(albumBatch)
			if (songBatch.isNotEmpty()) songDao.insertSongs(songBatch)
			if (artistBatch.isNotEmpty()) {
				artistDao.insertArtistsIgnoringConflicts(artistBatch.values.toList())
			}

			persistedSongCount += songBatch.size
			if (albumBatch.isNotEmpty()) {
				onProgress(
					SyncProgressStatus.Running(
						entity = EntitySyncStatus.ALBUM,
						message = SyncProgressMessage.Saved,
						progress = EntitySyncProgress(amount = persistedAlbumCount)
					)
				)
			}
			if (songBatch.isNotEmpty()) {
				onProgress(
					SyncProgressStatus.Running(
						entity = EntitySyncStatus.SONG,
						message = SyncProgressMessage.Saved,
						progress = EntitySyncProgress(
							amount = persistedSongCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
						)
					)
				)
			}

			albumBatch.clear()
			songBatch.clear()
			artistBatch.clear()
		}

		for ((album, songs) in output) {
			albumBatch.add(album)
			validAlbumIds.add(album.albumId)
			persistedAlbumCount++

			if (album.artistId.isNotBlank()) {
				addArtist(
					ArtistEntity(
						artistId = album.artistId,
						name = album.artistName ?: album.artistId,
						coverArtId = album.coverArtId
					)
				)
			}

			for (song in songs) {
				songBatch.add(song)
				validSongIds.add(song.songId)

				if (song.artistId.isNotBlank()) {
					addArtist(
						ArtistEntity(
							artistId = song.artistId,
							name = song.artistName ?: song.artistId,
							albumCount = 0,
							coverArtId = song.coverArtId
						)
					)
				}

				for ((id, name) in song.artists + song.albumArtists) {
					if (id.isNotBlank()) {
						addArtist(
							ArtistEntity(
								artistId = id,
								name = name,
								albumCount = 0,
								coverArtId = song.coverArtId
							)
						)
					}
				}

				if (songBatch.size >= songChunkSize) flushBatches()
			}

			if (albumBatch.size >= dbChunkSize) flushBatches()
		}

		closer.join()
		flushBatches()

		Logger.i(
			"DbRepository",
			"- Sync result: $persistedAlbumCount albums, $persistedSongCount songs"
		)
		onProgress(
			SyncProgressStatus.Running(
				entity = EntitySyncStatus.ALBUM,
				message = SyncProgressMessage.Finished,
				progress = EntitySyncProgress(amount = persistedAlbumCount)
			)
		)
		onProgress(
			SyncProgressStatus.Running(
				entity = EntitySyncStatus.SONG,
				message = SyncProgressMessage.Finished,
				progress = EntitySyncProgress(
					amount = persistedSongCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
				)
			)
		)

		validAlbumIds to validSongIds
	}

	private suspend fun fetchPlaylistData(playlistId: String): PlaylistSyncData? {
		val playlist = try {
			server.getPlaylist(playlistId)
		} catch (e: CancellationException) {
			throw e
		} catch (e: SerializationException) {
			Logger.e("DbRepository", "Could not deserialize playlist $playlistId; skipping it", e)
			return null
		}

		return PlaylistSyncData(
			playlistId = playlistId,
			songs = playlist.songs.map { it.toEntity() }
		)
	}

	private suspend fun persistPlaylist(data: PlaylistSyncData) {
		data.songs.chunked(dbChunkSize).forEach { chunk -> songDao.insertSongs(chunk) }

		val crossRefs = data.songs.mapIndexed { index, song ->
			PlaylistSongCrossRef(
				playlistId = data.playlistId,
				songId = song.songId,
				position = index
			)
		}

		if (crossRefs.isEmpty()) {
			playlistDao.deletePlaylistSongCrossRefs(data.playlistId)
		} else {
			playlistDao.replacePlaylistSongs(data.playlistId, crossRefs)
		}
	}

	private suspend fun syncAllPlaylistSongs(
		playlists: List<PlaylistEntity>,
		onProgress: suspend (SyncProgressStatus) -> Unit
	): Set<String> = coroutineScope {
		if (playlists.isEmpty()) {
			onProgress(
				SyncProgressStatus.Running(
					entity = EntitySyncStatus.PLAYLIST,
					message = SyncProgressMessage.Finished,
					progress = EntitySyncProgress(0, 0)
				)
			)
			return@coroutineScope emptySet()
		}

		val input = Channel<PlaylistEntity>(capacity = syncWorkerCount)
		val output = Channel<PlaylistSyncData>(capacity = 1)
		val fetchedCount = AtomicInt(0)
		val progressMutex = Mutex()

		suspend fun reportProgress(message: SyncProgressMessage, amount: Int) {
			progressMutex.withLock {
				onProgress(
					SyncProgressStatus.Running(
						entity = EntitySyncStatus.PLAYLIST,
						message = message,
						progress = EntitySyncProgress(amount, playlists.size)
					)
				)
			}
		}

		val producer = launch {
			try {
				playlists.forEach { input.send(it) }
			} finally {
				input.close()
			}
		}

		val workers = List(minOf(syncWorkerCount, playlists.size)) {
			launch {
				for ((playlistId) in input) {
					val data = fetchPlaylistData(playlistId)
					val done = fetchedCount.incrementAndGet()
					reportProgress(SyncProgressMessage.Indexing, done)
					if (data != null) output.send(data)
				}
			}
		}

		val closer = launch {
			try {
				producer.join()
				workers.joinAll()
			} finally {
				output.close()
			}
		}

		val validSongIds = mutableSetOf<String>()
		var persistedCount = 0
		for (data in output) {
			persistPlaylist(data)
			data.songs.forEach { validSongIds.add(it.songId) }
			persistedCount++
			reportProgress(SyncProgressMessage.Saved, persistedCount)
		}

		closer.join()
		reportProgress(SyncProgressMessage.Finished, playlists.size)
		validSongIds
	}

	private suspend fun removeEverythingInternal() {
		albumDao.clearAllAlbums()
		playlistDao.clearAllPlaylists()
		songDao.clearAllSongs()
		genreDao.clearAllGenres()
		artistDao.clearAllArtists()
		radioDao.clearAllRadios()
		lyricDao.clearAllLyrics()
		syncDao.clearAllActions()
		Logger.i("DbRepository", "Database wiped completely.")
	}

	fun removeEverything(): Flow<SyncProgressStatus> = progressFlow {
		removeEverythingInternal()
	}

	fun syncEverything(): Flow<SyncProgressStatus> = progressFlow { onProgress ->
		withContext(Dispatchers.IO) {
			coroutineScope {
				val playlists = coroutineScope {
					val genresDeferred = async { syncGenresInternal(onProgress) }
					val radiosDeferred = async {
						try {
							syncRadiosInternal(onProgress)
						} catch (e: ServerException) {
							Logger.e(
								tag = "DbRepository",
								msg = "Could not sync radio stations; this server may not support radios",
								tr = e
							)
						}
					}
					val artistsDeferred = async { syncArtistsInternal(onProgress) }
					val playlistsDeferred = async { syncPlaylistsInternal(onProgress) }

					genresDeferred.await()
					radiosDeferred.await()
					artistsDeferred.await()
					playlistsDeferred.await()
				}

				val (libraryResult, playlistSongIds) = coroutineScope {
					val libraryDeferred = async { syncLibraryStream(onProgress) }
					val playlistSongsDeferred = async {
						syncAllPlaylistSongs(playlists, onProgress)
					}
					libraryDeferred.await() to playlistSongsDeferred.await()
				}

				albumDao.deleteObsoleteAlbums(libraryResult.first)
				songDao.deleteObsoleteSongs(libraryResult.second + playlistSongIds)
			}
		}
	}

	fun syncLibrarySongs(): Flow<SyncProgressStatus> = progressFlow { onProgress ->
		withContext(Dispatchers.IO) { syncLibraryStream(onProgress) }
	}

	private suspend fun syncPlaylistsInternal(
		onProgress: suspend (SyncProgressStatus) -> Unit
	): List<PlaylistEntity> {
		onProgress(
			SyncProgressStatus.Running(
				EntitySyncStatus.PLAYLIST,
				SyncProgressMessage.Indexing
			)
		)
		val remotePlaylists = server.getPlaylists()
		val playlistEntities = remotePlaylists.map { it.toEntity() }
		val validPlaylistIds = playlistEntities.map { it.playlistId }.toSet()

		playlistEntities.chunked(dbChunkSize)
			.forEach { chunk -> playlistDao.insertPlaylists(chunk) }
		playlistDao.deleteObsoletePlaylists(validPlaylistIds)

		Logger.i("DbRepository", "- Playlist sync result: ${playlistEntities.size} playlists found")
		onProgress(
			SyncProgressStatus.Running(
				entity = EntitySyncStatus.PLAYLIST,
				message = SyncProgressMessage.Finished,
				progress = EntitySyncProgress(playlistEntities.size, playlistEntities.size)
			)
		)
		return playlistEntities
	}

	fun syncPlaylists(): Flow<SyncProgressStatus> = progressFlow { onProgress ->
		withContext(Dispatchers.IO) { syncPlaylistsInternal(onProgress) }
	}

	private suspend fun syncPlaylistSongsInternal(
		playlistId: String,
		onProgress: suspend (SyncProgressStatus) -> Unit
	) {
		onProgress(
			SyncProgressStatus.Running(
				EntitySyncStatus.PLAYLIST,
				SyncProgressMessage.Indexing
			)
		)
		val data = fetchPlaylistData(playlistId)
			?: return
		persistPlaylist(data)

		Logger.i("DbRepository", "- Playlist [${data.playlistId}] synced: ${data.songs.size} songs")
		onProgress(
			SyncProgressStatus.Running(
				entity = EntitySyncStatus.PLAYLIST,
				message = SyncProgressMessage.Finished,
				progress = EntitySyncProgress(1, 1)
			)
		)
	}

	fun syncPlaylistSongs(playlistId: String): Flow<SyncProgressStatus> =
		progressFlow { onProgress ->
			withContext(Dispatchers.IO) { syncPlaylistSongsInternal(playlistId, onProgress) }
		}

	private suspend fun syncGenresInternal(onProgress: suspend (SyncProgressStatus) -> Unit) {
		onProgress(SyncProgressStatus.Running(EntitySyncStatus.GENRE, SyncProgressMessage.Indexing))
		val entities = server.getGenres().map { it.toEntity() }
		entities.chunked(dbChunkSize).forEach { genreDao.insertGenres(it) }
		genreDao.deleteObsoleteGenres(entities.map { it.genreName }.toSet())
		Logger.i("DbRepository", "- Genres Synced: ${entities.size} genres found")
		onProgress(
			SyncProgressStatus.Running(
				EntitySyncStatus.GENRE,
				SyncProgressMessage.Finished,
				EntitySyncProgress(entities.size, entities.size)
			)
		)
	}

	fun syncGenres(): Flow<SyncProgressStatus> = progressFlow { onProgress ->
		withContext(Dispatchers.IO) { syncGenresInternal(onProgress) }
	}

	private suspend fun syncArtistsInternal(onProgress: suspend (SyncProgressStatus) -> Unit) {
		onProgress(
			SyncProgressStatus.Running(
				EntitySyncStatus.ARTIST,
				SyncProgressMessage.Indexing
			)
		)
		val remoteArtists = server.getArtists().map { it.toEntity() }
		val existingMap = artistDao.getArtistsByIds(remoteArtists.map { it.artistId }).associateBy { it.artistId }
		val artistsToInsert = remoteArtists.map { remote ->
			val existing = existingMap[remote.artistId]
			if (existing != null) {
				remote.copy(
					artistImageUrl = remote.artistImageUrl ?: existing.artistImageUrl,
					biography = remote.biography ?: existing.biography,
					lastFmUrl = remote.lastFmUrl ?: existing.lastFmUrl,
					similarArtistIds = remote.similarArtistIds.ifEmpty { existing.similarArtistIds },
					starredAt = remote.starredAt ?: existing.starredAt
				)
			} else {
				remote
			}
		}

		artistsToInsert.chunked(dbChunkSize).forEach { artistDao.insertArtists(it) }
		artistDao.deleteObsoleteArtists(remoteArtists.map { it.artistId }.toSet())
		Logger.i("DbRepository", "- Artists Synced: ${remoteArtists.size} artists found")
		onProgress(
			SyncProgressStatus.Running(
				EntitySyncStatus.ARTIST,
				SyncProgressMessage.Finished,
				EntitySyncProgress(remoteArtists.size, remoteArtists.size)
			)
		)
	}

	fun syncArtists(): Flow<SyncProgressStatus> = progressFlow { onProgress ->
		withContext(Dispatchers.IO) { syncArtistsInternal(onProgress) }
	}

	private suspend fun syncRadiosInternal(onProgress: suspend (SyncProgressStatus) -> Unit) {
		val radioServer = sessionManager.radio ?: return
		onProgress(SyncProgressStatus.Running(EntitySyncStatus.RADIO, SyncProgressMessage.Indexing))
		val entities = radioServer.getRadioStations().map { it.toEntity() }
		entities.chunked(dbChunkSize).forEach { radioDao.insertRadios(it) }
		radioDao.deleteObsoleteRadios(entities.map { it.radioId }.toSet())
		Logger.i("DbRepository", "- Radios Synced: ${entities.size} stations found")
		onProgress(
			SyncProgressStatus.Running(
				EntitySyncStatus.RADIO,
				SyncProgressMessage.Finished,
				EntitySyncProgress(entities.size, entities.size)
			)
		)
	}

	fun syncRadios(): Flow<SyncProgressStatus> = progressFlow { onProgress ->
		withContext(Dispatchers.IO) { syncRadiosInternal(onProgress) }
	}

	suspend fun fetchArtistMetadata(artistId: String, force: Boolean = false): Result<DomainArtist> = runDbOp {
		val currentEntity = artistDao.getArtistById(artistId)
			?: throw Exception("Artist not found in local DB")
		var bio = if (force) null else currentEntity.biography
		var similarIds = currentEntity.similarArtistIds
		var lastFmUrl = if (force) null else currentEntity.lastFmUrl
		var coverArtId = if (force) null else (currentEntity.coverArtId ?: currentEntity.artistImageUrl)

		if (sessionManager.server != null && !sessionManager.isLocal()) {
			runCatching {
				val artistInfo = server.getArtistInfo(artistId)
				if (force || bio.isNullOrBlank()) bio = artistInfo.biography ?: bio
				if (similarIds.isEmpty()) similarIds = artistInfo.similarArtists.map { it.id }
				if (force || lastFmUrl.isNullOrBlank()) lastFmUrl = artistInfo.lastFmUrl ?: lastFmUrl
			}
		}

		if (preferenceManager.artistMetadataEnabled && (force || coverArtId.isNullOrBlank() || bio.isNullOrBlank() || lastFmUrl.isNullOrBlank() || similarIds.isEmpty())) {
			runCatching {
				val externalMetadata = artistMetadataProvider.fetchMetadata(
					artistId = artistId,
					artistName = currentEntity.name,
					musicBrainzId = currentEntity.musicBrainzId
				)
				if (force || coverArtId.isNullOrBlank()) coverArtId = externalMetadata.imageUrl ?: coverArtId
				if (force || bio.isNullOrBlank()) bio = externalMetadata.bio ?: bio
				if (force || lastFmUrl.isNullOrBlank()) lastFmUrl = externalMetadata.lastFmUrl ?: lastFmUrl
				if (force || similarIds.isEmpty()) {
					val matchedIds = externalMetadata.similarArtistNames.mapNotNull { name ->
						artistDao.searchArtistsList(name).firstOrNull()?.artistId
					}.distinct()
					if (matchedIds.isNotEmpty()) {
						similarIds = matchedIds
					}
				}
			}
		}

		val updatedEntity = currentEntity.copy(
			biography = bio,
			similarArtistIds = similarIds,
			lastFmUrl = lastFmUrl,
			coverArtId = coverArtId,
			artistImageUrl = coverArtId
		)

		artistDao.insertArtist(updatedEntity)
		updatedEntity.toDomainModel()
	}
}

suspend fun Flow<SyncProgressStatus>.collectOrThrow(
	onProgress: suspend (SyncProgressStatus) -> Unit = {}
) {
	var completed = false

	collect { status ->
		when (status) {
			is SyncProgressStatus.Failed -> throw status.throwable
			SyncProgressStatus.Completed -> completed = true
			else -> onProgress(status)
		}
	}

	check(completed) {
		"Sync flow completed without a completion event"
	}
}
