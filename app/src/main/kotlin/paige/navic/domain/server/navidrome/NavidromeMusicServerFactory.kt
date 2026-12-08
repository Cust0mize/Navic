/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server.navidrome

import okhttp3.OkHttpClient
import paige.navic.core.common.util.network.RateLimitInterceptor
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.MusicServer
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.ShareServer
import paige.navic.domain.server.UserCredentials
import paige.navic.domain.server.navidrome.api.NavidromeClient
import paige.navic.domain.server.subsonic.SubsonicMusicServerFactory
import paige.navic.preferences.AccountSettings
import paige.navic.util.network.buildKtorEngine

class NavidromeMusicServerFactory(
	accountSettings: AccountSettings,
	private val accountStore: AccountStore,
	private val okHttpClient: OkHttpClient
) : SubsonicMusicServerFactory(
	accountSettings, okHttpClient
) {
	private val ktorEngine by lazy {
		buildKtorEngine(
			okHttpClient.newBuilder()
				.addInterceptor(RateLimitInterceptor())
				.build()
		)
	}

	override fun create(baseUrl: String, authorization: AuthorizationData): MusicServer {
		val navidromeToken = authorization as? AuthorizationData.NavidromeToken
			?: return super.create(
				baseUrl,
				authorization
			)
		val server = super.create(
			baseUrl, AuthorizationData.SubsonicToken(
				username = authorization.username,
				token = authorization.subsonicToken,
				salt = authorization.subsonicSalt
			)
		)
		val shares = server as? ShareServer ?: return server

		return NavidromeMusicServer(
			delegate = server,
			subsonicShares = shares,
			navidrome = NavidromeClient(
				baseUrl,
				ktorEngine,
				sessionToken = navidromeToken.token,
				onRefreshToken = { navidromeToken ->
					val id = accountStore.activeAccountId ?: return@NavidromeClient

					accountStore.updateNavidromeAuthorization(id, navidromeToken)
				},
				onUnauthorized = {
					val account = accountStore.activeAccount
					val credentials = account?.credentials() as? UserCredentials.Password
					if (account == null || credentials == null) {
						null
					} else {
						// the saved jwt expired or was revoked, log in again
						val refreshed = runCatching {
							authenticate(account.baseUrl, credentials, ServerType.NAVIDROME)
						}.getOrNull() as? AuthorizationData.NavidromeToken
						refreshed?.let {
							accountStore.updateNavidromeAuthorization(account.id, it.token)
							it.token
						}
					}
				}
			),
			baseUrl = baseUrl,
			username = navidromeToken.username
		)
	}

	override suspend fun authenticate(
		baseUrl: String,
		credentials: UserCredentials,
		serverType: ServerType
	): AuthorizationData {
		return runCatching {
			NavidromeClient.login(
				client = NavidromeClient.createKtorClient(ktorEngine),
				baseUrl = baseUrl,
				username = (credentials as? UserCredentials.Password)?.username
					?: error("no username provided"),
				password = credentials.password
			).let {
				AuthorizationData.NavidromeToken(
					username = it.username,
					token = it.token,
					subsonicSalt = it.subsonicSalt,
					subsonicToken = it.subsonicToken
				)
			}
		}.getOrNull() ?: super.authenticate(baseUrl, credentials, serverType)
	}
}
