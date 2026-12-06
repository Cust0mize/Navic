/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import paige.navic.database.entity.PendingScrobbleEntity

@Dao
interface PendingScrobbleDao {
	@Insert
	suspend fun insert(item: PendingScrobbleEntity)

	@Query("SELECT * FROM PendingScrobbleEntity ORDER BY id ASC")
	suspend fun getAll(): List<PendingScrobbleEntity>

	@Query("SELECT COUNT(*) FROM PendingScrobbleEntity")
	suspend fun count(): Int

	@Query("DELETE FROM PendingScrobbleEntity WHERE id IN (:ids)")
	suspend fun remove(ids: List<Int>)

	@Query("DELETE FROM PendingScrobbleEntity WHERE target = :target")
	suspend fun removeByTarget(target: String)
}
