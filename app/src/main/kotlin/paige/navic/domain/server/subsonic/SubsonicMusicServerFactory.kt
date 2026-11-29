/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server.subsonic

import dev.zt64.subsonic.client.SubsonicAuth
import dev.zt64.subsonic.client.SubsonicClient
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import okhttp3.OkHttpClient
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.MusicServer
import paige.navic.domain.server.RemoteMusicServerFactory
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.UserCredentials
import paige.navic.preferences.AccountSettings
import paige.navic.util.network.buildKtorEngine

open class SubsonicMusicServerFactory(
	private val accountSettings: AccountSettings,
	private val okHttpClient: OkHttpClient
) : RemoteMusicServerFactory {
	override fun create(baseUrl: String, authorization: AuthorizationData): MusicServer {
		val auth = when (authorization) {
			is AuthorizationData.SubsonicUsername -> SubsonicAuth.Token(
				username = authorization.username,
				password = authorization.password
			)

			is AuthorizationData.SubsonicToken -> SubsonicAuth.Token(
				username = authorization.username,
				token = authorization.token,
				salt = authorization.salt
			)

			is AuthorizationData.SubsonicApiKey -> SubsonicAuth.Key(apiKey = authorization.apiKey)
			else -> SubsonicAuth.None
		}

		return SubsonicMusicServer(
			client = createClient(baseUrl, auth),
			username = (authorization as? AuthorizationData.SubsonicUsername)?.username
				?: (authorization as? AuthorizationData.SubsonicToken)?.username
		)
	}

	override suspend fun authenticate(
		baseUrl: String,
		credentials: UserCredentials,
		serverType: ServerType
	): AuthorizationData = when (credentials) {
		is UserCredentials.Password -> AuthorizationData.SubsonicUsername(
			username = credentials.username,
			password = credentials.password
		)

		is UserCredentials.ApiKey -> AuthorizationData.SubsonicApiKey(credentials.apiKey)
	}

	private fun createClient(baseUrl: String, auth: SubsonicAuth) = SubsonicClient.Companion(
		baseUrl = baseUrl,
		auth = auth,
		client = USER_AGENT,
		clientConfig = {
			install(UserAgent) {
				agent = USER_AGENT
			}

			val customHeaders = accountSettings.customHeadersMap()
			if (customHeaders.isNotEmpty()) {
				defaultRequest {
					customHeaders.forEach { (key, value) -> header(key, value) }
				}
			}
		},
		engine = buildKtorEngine(okHttpClient)
	)

	private companion object {
		const val USER_AGENT = "Navic"
	}
}
