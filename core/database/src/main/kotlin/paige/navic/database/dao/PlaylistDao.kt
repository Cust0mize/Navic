/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.dao

import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.RawQuery
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import androidx.room3.Update
import paige.navic.core.common.util.Logger
import paige.navic.database.entity.PendingPlaylistEntryEntity
import paige.navic.database.entity.PlaylistEntity
import paige.navic.database.entity.PlaylistSongCrossRef
import paige.navic.database.entity.QueueSong
import paige.navic.database.relation.PlaylistWithSongs
import kotlin.time.Instant

@Dao
interface PlaylistDao {
	@Transaction
	@RawQuery
	fun getPlaylistsByQuery(query: RoomRawQuery): PagingSource<Int, PlaylistWithSongs>

	@RawQuery
	suspend fun getPlaylistIdsByQuery(query: RoomRawQuery): List<String>

	@Transaction
	@Query("SELECT * FROM PlaylistEntity WHERE playlistId IN (:ids)")
	suspend fun getPlaylistsByIds(ids: List<String>): List<PlaylistWithSongs>

	@Query("SELECT * FROM PlaylistEntity ORDER BY name COLLATE NOCASE LIMIT :limit OFFSET :offset")
	suspend fun getPlaylistsPage(limit: Int, offset: Int): List<PlaylistEntity>

	@Query("SELECT COUNT(*) FROM PlaylistEntity")
	suspend fun getPlaylistCount(): Int

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPlaylist(playlist: PlaylistEntity)

	@Update
	suspend fun updatePlaylist(playlist: PlaylistEntity)

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPlaylists(playlists: List<PlaylistEntity>)

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPlaylistSongCrossRefs(crossRefs: List<PlaylistSongCrossRef>)

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertPendingPlaylistEntries(entries: List<PendingPlaylistEntryEntity>)

	@Query("SELECT * FROM PendingPlaylistEntry")
	suspend fun getAllPendingPlaylistEntries(): List<PendingPlaylistEntryEntity>

	@Query("DELETE FROM PendingPlaylistEntry WHERE playlistId = :playlistId")
	suspend fun deletePendingPlaylistEntries(playlistId: String)

	@Query("SELECT playlistId FROM PlaylistEntity WHERE substr(playlistId, 1, length(:prefix)) = :prefix")
	suspend fun getPlaylistIdsByPrefix(prefix: String): List<String>

	@Query("SELECT * FROM PlaylistSongCrossRef WHERE playlistId = :playlistId ORDER BY position")
	suspend fun getPlaylistSongCrossRefs(playlistId: String): List<PlaylistSongCrossRef>

	@Transaction
	suspend fun replaceImportedPlaylist(
		playlist: PlaylistEntity,
		crossRefs: List<PlaylistSongCrossRef>,
		pendingEntries: List<PendingPlaylistEntryEntity>
	) {
		if (getPlaylistEntityById(playlist.playlistId) == null) {
			insertPlaylist(playlist)
		} else {
			updatePlaylist(playlist)
		}
		replacePlaylistSongs(playlist.playlistId, crossRefs)
		deletePendingPlaylistEntries(playlist.playlistId)
		insertPendingPlaylistEntries(pendingEntries)
	}

	@Transaction
	suspend fun replacePlaylistContents(
		playlist: PlaylistEntity,
		crossRefs: List<PlaylistSongCrossRef>,
		pendingEntries: List<PendingPlaylistEntryEntity>
	) {
		if (getPlaylistEntityById(playlist.playlistId) == null) return
		updatePlaylist(playlist)
		replacePlaylistSongs(playlist.playlistId, crossRefs)
		deletePendingPlaylistEntries(playlist.playlistId)
		insertPendingPlaylistEntries(pendingEntries)
	}

	@Query("UPDATE PlaylistEntity SET songCount = songCount + :count WHERE playlistId = :playlistId")
	suspend fun incrementPlaylistSongCount(playlistId: String, count: Int)

	@Transaction
	suspend fun appendPlaylistSongs(playlistId: String, crossRefs: List<PlaylistSongCrossRef>) {
		insertPlaylistSongCrossRefs(crossRefs)
		incrementPlaylistSongCount(playlistId, crossRefs.size)
	}

	@Transaction
	@Query("SELECT * FROM PlaylistEntity WHERE playlistId = :playlistId LIMIT 1")
	suspend fun getPlaylistById(playlistId: String): PlaylistWithSongs?

	@Query("SELECT * FROM PlaylistEntity WHERE playlistId = :playlistId LIMIT 1")
	suspend fun getPlaylistEntityById(playlistId: String): PlaylistEntity?

	@Query("DELETE FROM PlaylistEntity WHERE playlistId = :playlistId")
	suspend fun deletePlaylist(playlistId: String)

	@Query("DELETE FROM PlaylistSongCrossRef WHERE playlistId = :playlistId")
	suspend fun deletePlaylistSongCrossRefs(playlistId: String)

	@Transaction
	suspend fun replacePlaylistSongs(playlistId: String, crossRefs: List<PlaylistSongCrossRef>) {
		deletePlaylistSongCrossRefs(playlistId)
		insertPlaylistSongCrossRefs(crossRefs)
	}

	@Query("DELETE FROM PlaylistEntity")
	suspend fun clearAllPlaylists()

	@Query("SELECT playlistId FROM PlaylistEntity")
	suspend fun getAllPlaylistIds(): List<String>

	@Query("SELECT * FROM PlaylistEntity")
	suspend fun getAllPlaylists(): List<PlaylistEntity>

	@Query("SELECT * FROM PlaylistEntity WHERE name LIKE '%' || :query || '%' COLLATE NOCASE LIMIT :limit OFFSET :offset")
	suspend fun searchPlaylistsPage(query: String, limit: Int, offset: Int): List<PlaylistEntity>

	@Transaction
	@Query("SELECT * FROM PlaylistEntity WHERE name LIKE '%' || :query || '%' COLLATE NOCASE")
	suspend fun searchPlaylistsList(query: String): List<PlaylistWithSongs>

	@Query("SELECT COUNT(*) FROM PlaylistEntity WHERE name LIKE '%' || :query || '%' COLLATE NOCASE")
	suspend fun searchPlaylistCount(query: String): Int

	@Query(
		"""
		SELECT s.* FROM SongEntity s
		INNER JOIN PlaylistSongCrossRef ps ON s.songId = ps.songId
		WHERE ps.playlistId = :playlistId
		ORDER BY ps.position ASC
		LIMIT :limit OFFSET :offset
	"""
	)
	suspend fun getPlaylistSongs(
		playlistId: String,
		limit: Int,
		offset: Int
	): List<paige.navic.database.entity.SongEntity>

	@Query(
		"""
		SELECT s.songId AS id, s.title, s.artistName, s.artistId, s.albumTitle, s.belongsToAlbumId AS albumId, s.artists, s.albumArtists, s.duration, s.coverArtId, s.filePath, s.fileExtension, s.bitRate, s.bitDepth, s.sampleRate, s.year, s.playCount, s.isExternal, s.explicitStatus, s.replayGain
		FROM SongEntity s
		INNER JOIN PlaylistSongCrossRef ps ON s.songId = ps.songId
		WHERE ps.playlistId = :playlistId
		ORDER BY ps.position ASC
		LIMIT :limit OFFSET :offset
	"""
	)
	suspend fun getPlaylistPlayableSongs(
		playlistId: String,
		limit: Int,
		offset: Int
	): List<QueueSong>

	@Query("SELECT EXISTS(SELECT 1 FROM PlaylistEntity WHERE playlistId = :playlistId AND starredAt IS NOT NULL)")
	suspend fun isPlaylistStarred(playlistId: String): Boolean

	@Query("UPDATE PlaylistEntity SET starredAt = :starredAt WHERE playlistId = :playlistId")
	suspend fun updatePlaylistStarredAt(playlistId: String, starredAt: Instant?)

	@Transaction
	suspend fun deleteObsoletePlaylists(remoteIds: Set<String>) {
		getAllPlaylistIds().forEach { localId ->
			if (localId !in remoteIds && !localId.startsWith("local_")) {
				Logger.w("PlaylistDao", "playlist $localId no longer exists remotely")
				deletePlaylist(localId)
			}
		}
	}
}
