/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.listeners

import androidx.media3.common.Player

// the discord impl lives in the app's flavor source sets, so the player only
// knows how to ask for one
fun interface DiscordIntegrationFactory {
	fun create(player: Player): ExoDiscordIntegration
}
