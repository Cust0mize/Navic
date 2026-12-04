/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.query

import androidx.room3.RoomRawQuery
import paige.navic.domain.model.DomainFilter
import paige.navic.domain.model.DomainSongListType

fun DomainSongListType.toSqlQuery(
	reversed: Boolean = false,
	filters: Set<DomainFilter> = emptySet(),
	idsOnly: Boolean = false,
	queueSongs: Boolean = false,
	limit: Int? = null,
	randomOrder: Boolean = false
): RoomRawQuery {
	val whereClauses = mutableListOf<String>()
	val args = mutableListOf<Any>()

	when (this) {
		is DomainSongListType.ByArtist -> {
			whereClauses.add("artistId = ?")
			args.add(artistId)
		}

		is DomainSongListType.ByGenre -> {
			whereClauses.add("(genre = ? OR genres LIKE '%' || ? || '%')")
			args.add(genre)
			args.add(genre)
		}

		else -> {}
	}

	if (filters.contains(DomainFilter.Starred)) {
		whereClauses.add("starredAt IS NOT NULL")
	}

	if (filters.contains(DomainFilter.Downloaded)) {
		whereClauses.add(
			"songId IN (SELECT songId FROM DownloadEntity WHERE status = 'DOWNLOADED')",
		)
	}

	val whereSql = if (whereClauses.isNotEmpty()) {
		" WHERE " + whereClauses.joinToString(" AND ")
	} else {
		""
	}

	val limitSql = limit?.let { " LIMIT $it" } ?: ""

	if (idsOnly) {
		val orderBy = if (randomOrder) "RANDOM()" else "songId"
		val sql = "SELECT songId FROM SongEntity$whereSql ORDER BY $orderBy$limitSql"
		return createRoomRawQuery(sql, args)
	}

	var orderBy = when (this) {
		DomainSongListType.FrequentlyPlayed -> "playCount DESC, LOWER(title) ASC"
		DomainSongListType.Newest -> "(SELECT AlbumEntity.createdAt FROM AlbumEntity WHERE AlbumEntity.albumId = SongEntity.belongsToAlbumId) DESC, LOWER(title) ASC"
		DomainSongListType.Random -> "RANDOM()"
		DomainSongListType.Rating -> "COALESCE(userRating, 0) DESC, LOWER(title) ASC"
		DomainSongListType.Year -> "COALESCE(year, 0) DESC, LOWER(title) ASC"
		is DomainSongListType.ByArtist -> "playCount DESC, LOWER(title) ASC"
		is DomainSongListType.ByGenre -> "playCount DESC, LOWER(title) ASC"
	}

	if (reversed && (this != DomainSongListType.Random)) {
		orderBy = orderBy.reverseOrder()
	}

	if (randomOrder) {
		orderBy = "RANDOM()"
	}

	val select = if (queueSongs) {
		"SELECT songId AS id, title, artistName, artistId, albumTitle, belongsToAlbumId AS albumId, artists, albumArtists, duration, coverArtId, filePath, fileExtension, bitRate, bitDepth, sampleRate, year, playCount, isExternal, explicitStatus, replayGain FROM SongEntity"
	} else {
		"SELECT * FROM SongEntity"
	}
	val sql = "$select$whereSql ORDER BY $orderBy$limitSql"

	return createRoomRawQuery(sql, args)
}
