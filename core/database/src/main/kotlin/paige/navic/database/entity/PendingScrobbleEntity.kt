/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.database.entity

import androidx.room3.Entity
import androidx.room3.PrimaryKey

enum class PendingScrobbleKind {
	LISTEN, LOVE
}

@Entity
data class PendingScrobbleEntity(
	@PrimaryKey(autoGenerate = true) val id: Int = 0,
	val target: String,
	val kind: PendingScrobbleKind,
	val artist: String,
	val track: String,
	val album: String? = null,
	val musicBrainzId: String? = null,
	val listenedAt: Long = 0L,
	val loved: Boolean = false
)
