/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.sync

import kotlin.time.Clock
import kotlin.time.Instant
import paige.navic.database.entity.SyncActionType

interface SyncActionQueue {
	fun enqueueAction(
		actionType: SyncActionType,
		itemId: String,
		time: Instant = Clock.System.now(),
		content: String? = null
	)
}
