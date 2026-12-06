/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session.account

import kotlinx.serialization.Serializable
import paige.navic.domain.server.AuthMethod
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.UserCredentials

@Serializable
data class Account(
	val id: String,
	val baseUrl: String,
	val serverType: ServerType? = null,
	val authMethod: AuthMethod = AuthMethod.Token,
	val username: String? = null,
	val password: String? = null,
	val apiKey: String? = null,
	val navidromeToken: String? = null,
	val navidromeSubsonicToken: String? = null,
	val navidromeSubsonicSalt: String? = null,
	val jellyfinToken: String? = null,
	val jellyfinUserId: String? = null,
	val localFolderUris: List<String> = emptyList(),
	val localExcludedFolderUris: List<String> = emptyList(),
	val localSeparators: String = AuthorizationData.LocalFolders.DEFAULT_SEPARATORS,
	val syncM3uPlaylists: Boolean = true
) {
	val hasCredentials: Boolean
		get() = credentials() != null || authorization() != null

	fun credentials(): UserCredentials? = when {
		serverType == ServerType.LOCAL -> null

		authMethod == AuthMethod.ApiKey ->
			apiKey?.takeIf(String::isNotBlank)?.let(UserCredentials::ApiKey)

		else -> {
			UserCredentials.Password(
				username?.takeIf(String::isNotBlank) ?: return null,
				password?.takeIf(String::isNotBlank) ?: return null
			)
		}
	}

	fun authorization(): AuthorizationData? = when {
		serverType == ServerType.LOCAL ->
			localFolderUris.takeIf { it.isNotEmpty() }?.let {
				AuthorizationData.LocalFolders(
					folderUris = it,
					syncM3uPlaylists = syncM3uPlaylists,
					excludedFolderUris = localExcludedFolderUris,
					separators = localSeparators
				)
			}

		serverType == ServerType.JELLYFIN -> {
			AuthorizationData.JellyfinToken(
				jellyfinToken?.takeIf(String::isNotBlank) ?: return null,
				jellyfinUserId?.takeIf(String::isNotBlank) ?: return null
			)
		}

		serverType == ServerType.NAVIDROME -> {
			AuthorizationData.NavidromeToken(
				this.username?.takeIf(String::isNotBlank) ?: return null,
				this.navidromeToken?.takeIf(String::isNotBlank) ?: return null,
				subsonicSalt = this.navidromeSubsonicSalt?.takeIf(String::isNotBlank)
					?: return null,
				subsonicToken = this.navidromeSubsonicToken?.takeIf(String::isNotBlank)
					?: return null
			)
		}

		authMethod == AuthMethod.ApiKey -> apiKey?.takeIf(String::isNotBlank)
			?.let(AuthorizationData::SubsonicApiKey)

		else -> {
			AuthorizationData.SubsonicUsername(
				username?.takeIf(String::isNotBlank) ?: return null,
				password?.takeIf(String::isNotBlank) ?: return null
			)
		}
	}

	fun isLocal() = serverType == ServerType.LOCAL
}
