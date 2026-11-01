/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import android.content.Context
import androidx.core.net.toUri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import paige.navic.R
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.ArtistDao
import paige.navic.database.dao.PlaylistDao
import paige.navic.database.dao.SongDao
import paige.navic.database.mapper.toDomainModel
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongCollection

@OptIn(UnstableApi::class)
class AndroidAutoLibrary(
	private val application: Context,
	private val artistDao: ArtistDao,
	private val albumDao: AlbumDao,
	private val playlistDao: PlaylistDao,
	private val songDao: SongDao
) {
	fun getItem(id: String): MediaItem? = runBlocking {
		when {
			id == ROOT_ID -> browsable(ROOT_ID, "Navic")
			id == ARTISTS_ID -> browsable(
				ARTISTS_ID, application.getString(R.string.title_artists)
			)

			id == ALBUMS_ID -> browsable(
				ALBUMS_ID, application.getString(R.string.title_albums)
			)

			id == SONGS_ID -> browsable(
				SONGS_ID, application.getString(R.string.title_songs)
			)

			id == PLAYLISTS_ID -> browsable(
				PLAYLISTS_ID, application.getString(R.string.title_playlists)
			)

			id.hasPrefix(ARTIST_PREFIX) -> artistDao.getArtistById(id.stripPrefix(ARTIST_PREFIX))
				?.let { browsable(id, it.name, it.coverArtId) }

			id.hasPrefix(ALBUM_PREFIX) -> albumDao.getAlbumEntityById(id.stripPrefix(ALBUM_PREFIX))
				?.let { browsable(id, it.name, it.coverArtId, it.artistName) }

			id.hasPrefix(PLAYLIST_PREFIX) -> playlistDao.getPlaylistEntityById(
				id.stripPrefix(PLAYLIST_PREFIX)
			)?.let { browsable(id, it.name, it.coverArtId) }

			else -> songDao.getSongById(
				id.substringAfterLast(":")
			)
				?.toDomainModel()
				?.toMediaItem()
		}
	}

	fun getChildren(parentId: String, page: Int, pageSize: Int): ImmutableList<MediaItem> =
		runBlocking {
			val limit = pageSize.coerceIn(1, MAX_PAGE_SIZE)
			val offset = page.coerceAtLeast(0) * limit
			val items = when (parentId) {
				ROOT_ID -> listOf(
					browsable(ARTISTS_ID, title = application.getString(R.string.title_artists)),
					browsable(ALBUMS_ID, title = application.getString(R.string.title_albums)),
					browsable(SONGS_ID, title = application.getString(R.string.title_songs)),
					browsable(PLAYLISTS_ID, title = application.getString(R.string.title_playlists))
				)

				ARTISTS_ID -> artistDao.getArtistsPage(limit, offset).map {
					browsable(
						id = it.artistId.prefix(ARTIST_PREFIX),
						title = it.name,
						artworkId = it.coverArtId
					)
				}

				ALBUMS_ID -> albumDao.getAlbumsPage(limit, offset).map {
					browsable(
						id = it.albumId.prefix(ALBUM_PREFIX),
						title = it.name,
						artworkId = it.coverArtId,
						subtitle = it.artistName
					)
				}

				SONGS_ID -> songDao.getSongsPage(limit, offset)
					.map {
						it.toDomainModel()
							.toMediaItem(artworkUri = it.songId.contentProviderUri())
					}

				PLAYLISTS_ID -> playlistDao.getPlaylistsPage(limit, offset).map {
					browsable(
						id = it.playlistId.prefix(PLAYLIST_PREFIX),
						title = it.name,
						artworkId = it.coverArtId
					)
				}

				// whenever we are inside one of these views
				else -> when {
					parentId.hasPrefix(ARTIST_PREFIX) -> albumDao.getAlbumsByArtistId(
						parentId.stripPrefix(ARTIST_PREFIX),
						limit,
						offset
					).map {
						browsable(
							id = it.albumId.prefix(ALBUM_PREFIX),
							title = it.name,
							artworkId = it.coverArtId,
							subtitle = it.artistName
						)
					}

					parentId.hasPrefix(ALBUM_PREFIX) -> songDao.getAlbumSongs(
						albumId = parentId.stripPrefix(ALBUM_PREFIX),
						limit,
						offset
					).let { songEntities ->
						val albumEntity = albumDao.getAlbumById(
							parentId.stripPrefix(ALBUM_PREFIX)
						)?.toDomainModel() ?: return@let emptyList()


						songEntities.map { songEntity ->
							val song = songEntity.toDomainModel()

							song.toMediaItem(
								prefix = song.id
									.entityIndex(
										ALBUM_PREFIX,
										parentEntityId = albumEntity.id,
										index = (albumEntity as DomainSongCollection)
											.orderByDiscTrack()
											.indexOf(song)
									),
								artworkUri = song.id.contentProviderUri()
							)
						}
					}

					parentId.hasPrefix(PLAYLIST_PREFIX) -> playlistDao.getPlaylistSongs(
						playlistId = parentId.stripPrefix(PLAYLIST_PREFIX),
						limit,
						offset
					).let { songEntities ->
						val collection = playlistDao.getPlaylistById(
							parentId.stripPrefix(PLAYLIST_PREFIX)
						)?.toDomainModel() ?: return@let emptyList()


						songEntities.map { songEntity ->
							val song = songEntity.toDomainModel()

							song.toMediaItem(
								prefix = song.id
									.entityIndex(
										PLAYLIST_PREFIX,
										parentEntityId = collection.id,
										index = (collection as DomainSongCollection)
											.orderByDiscTrack()
											.indexOf(song)
									),
								artworkUri = song.id.contentProviderUri()
							)
						}
					}

					else -> emptyList()
				}
			}

			ImmutableList.copyOf(items)
		}

	fun expand(mediaId: String): List<MediaItem> = runBlocking {
		withContext(Dispatchers.IO) {
			val songs = if (!mediaId.startsWith("$PLAYABLE_PREFIX:")) {
				listOfNotNull(songDao.getSongById(mediaId)?.toDomainModel())
			} else {
				val parsedEntity = mediaId.parseEntityIndex()

				when (parsedEntity.entityType) {
					ALBUM_PREFIX -> albumDao.getAlbumById(
						parsedEntity.parentEntityId
					)
						?.toDomainModel()
						?.orderByDiscTrack()

					PLAYLIST_PREFIX -> playlistDao.getPlaylistById(
						parsedEntity.parentEntityId
					)
						?.toDomainModel()
						?.orderByDiscTrack()

					else -> listOfNotNull(
						songDao.getSongById(
							parsedEntity.entityId
						)?.toDomainModel()
					)
				}
			}

			return@withContext songs?.map { it.toMediaItem() }.orEmpty()
		}
	}

	fun search(query: String, page: Int, pageSize: Int): ImmutableList<MediaItem> = runBlocking {
		val limit = pageSize.coerceIn(1, MAX_PAGE_SIZE)
		val offset = page.coerceAtLeast(0) * limit

		val items = (
			songDao.searchSongsPage(
				query,
				limit,
				offset
			).map {
				it.toDomainModel().toMediaItem()
			} +
				albumDao.searchAlbumsPage(
					query,
					limit,
					offset
				).map {
					browsable(
						id = it.albumId.prefix(ALBUM_PREFIX),
						title = it.name,
						artworkId = it.coverArtId,
						subtitle = it.artistName
					)
				} + artistDao.searchArtistsPage(
				query,
				limit,
				offset
			).map {
				browsable(
					id = it.artistId.prefix(ARTIST_PREFIX),
					title = it.name,
					artworkId = it.coverArtId
				)
			} + playlistDao.searchPlaylistsPage(query, limit, offset).map {
				browsable(
					id = it.playlistId.prefix(PLAYLIST_PREFIX),
					title = it.name,
					artworkId = it.coverArtId
				)
			})
		ImmutableList.copyOf(items.take(limit))
	}

	fun searchCount(query: String): Int = runBlocking {
		songDao.searchSongCount(query) + albumDao.searchAlbumCount(query) + artistDao.searchArtistCount(
			query
		) + playlistDao.searchPlaylistCount(query)
	}

	private fun browsable(
		id: String,
		title: String?,
		artworkId: String? = null,
		subtitle: String? = null
	) = MediaItem.Builder()
		.apply {
			setMediaId(id)
			setMediaMetadata(
				MediaMetadata.Builder()
					.apply {
						setTitle(title)
						setSubtitle(subtitle)
						setArtworkUri(
							artworkId?.let {
								"content://${application.packageName}.cover-art/$it".toUri()
							}
						)
						setIsBrowsable(true)
						setIsPlayable(false)
					}.build()
			)
		}.build()

	companion object {
		private const val MAX_PAGE_SIZE = 500
		const val ROOT_ID = "root"
		const val ARTISTS_ID = "artists"
		const val ALBUMS_ID = "albums"
		const val SONGS_ID = "songs"
		const val PLAYLISTS_ID = "playlists"
		private const val ARTIST_PREFIX = "artist"
		private const val ALBUM_PREFIX = "album"
		private const val PLAYLIST_PREFIX = "playlist"
		private const val PLAYABLE_PREFIX = "playable"
	}

	private fun String.contentProviderUri() =
		"content://${application.packageName}.cover-art/$this".toUri()

	private fun String.prefix(prefix: String): String = "$prefix:$this"
	private fun String.hasPrefix(prefix: String): Boolean = this.startsWith("$prefix:")
	private fun String.stripPrefix(prefix: String): String = this.removePrefix("$prefix:")

	private fun String.entityIndex(entity: String, parentEntityId: String, index: Int) =
		"$PLAYABLE_PREFIX:$entity:$parentEntityId:$index:$this"

	private fun String.parseEntityIndex() = this.stripPrefix(PLAYABLE_PREFIX).split(":").let {
		EntityIndex(
			entityType = it[0],
			parentEntityId = it[1],
			index = it[2],
			entityId = it[3]
		)
	}

	private data class EntityIndex(
		val entityType: String,
		val parentEntityId: String,
		val index: String,
		val entityId: String
	)

	private fun DomainSongCollection.orderByDiscTrack(): List<DomainSong> = this.songs.sortedWith(
		compareBy(
			{ it.discNumber },
			{ it.trackNumber }
		)
	)
}
