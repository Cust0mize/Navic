/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server

interface MusicProviderFactory {
	fun create(baseUrl: String, authorization: AuthorizationData): MusicProvider
}

interface RemoteMusicServerFactory : MusicProviderFactory {
	suspend fun authenticate(
		baseUrl: String,
		credentials: UserCredentials,
		serverType: ServerType
	): AuthorizationData
}
