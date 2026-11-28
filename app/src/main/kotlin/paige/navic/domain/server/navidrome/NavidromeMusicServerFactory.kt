/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server.navidrome

import okhttp3.OkHttpClient
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.MusicServer
import paige.navic.domain.server.ShareServer
import paige.navic.domain.server.navidrome.api.NavidromeClient
import paige.navic.domain.server.subsonic.SubsonicMusicServerFactory
import paige.navic.preferences.AccountSettings
import paige.navic.util.network.RateLimitInterceptor
import paige.navic.util.network.buildKtorEngine

class NavidromeMusicServerFactory(
	accountSettings: AccountSettings,
	private val okHttpClient: OkHttpClient
) : SubsonicMusicServerFactory(
	accountSettings, okHttpClient
) {
	override fun create(baseUrl: String, authorization: AuthorizationData): MusicServer {
		val server = super.create(baseUrl, authorization)
		val token = authorization as? AuthorizationData.SubsonicToken ?: return server
		val shares = server as? ShareServer ?: return server

		val engine = buildKtorEngine(
			okHttpClient.newBuilder()
				.addInterceptor(RateLimitInterceptor())
				.build()
		)

		return NavidromeMusicServer(
			delegate = server,
			subsonicShares = shares,
			navidrome = NavidromeClient(
				baseUrl = baseUrl,
				username = token.username,
				password = token.password,
				engine = engine
			),
			baseUrl = baseUrl,
			username = token.username
		)
	}
}
