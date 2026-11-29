/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server.navidrome.api.domain

import kotlinx.serialization.Serializable

@Serializable
data class NavidromeAuthResponse(
	val token: String,
	val username: String,
	val subsonicToken: String,
	val subsonicSalt: String
)
