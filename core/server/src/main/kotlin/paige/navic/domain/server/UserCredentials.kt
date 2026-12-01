/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server

enum class AuthMethod {
	Token,
	ApiKey
}

sealed interface AuthorizationData {
	data class NavidromeToken(
		val username: String,
		val token: String,
		val subsonicSalt: String,
		val subsonicToken: String
	) : AuthorizationData

	data class SubsonicToken(
		val username: String,
		val token: String,
		val salt: String
	) : AuthorizationData

	data class SubsonicUsername(
		val username: String,
		val password: String
	) : AuthorizationData

	data class SubsonicApiKey(
		val apiKey: String
	) : AuthorizationData

	data class JellyfinToken(
		val accessToken: String,
		val userId: String
	) : AuthorizationData

	data class LocalFolders(
		val folderUris: List<String>,
		val syncM3uPlaylists: Boolean = true,
		val excludedFolderUris: List<String> = emptyList(),
		val separators: String = DEFAULT_SEPARATORS
	) : AuthorizationData {
		companion object {
			const val DEFAULT_SEPARATORS = ";/,&"
		}
	}
}

sealed interface UserCredentials {
	data class Password(val username: String, val password: String) : UserCredentials

	data class ApiKey(val apiKey: String) : UserCredentials
}
