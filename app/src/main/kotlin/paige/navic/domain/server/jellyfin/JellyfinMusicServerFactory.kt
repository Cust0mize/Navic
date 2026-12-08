/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.server.jellyfin

import android.content.Context
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidContentException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.api.operations.AuthenticationApi
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import paige.navic.BuildConfig
import paige.navic.database.dao.RadioDao
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.DatabaseRadioServer
import paige.navic.domain.server.InvalidCredentialsException
import paige.navic.domain.server.MusicServer
import paige.navic.domain.server.RemoteMusicServerFactory
import paige.navic.domain.server.ServerException
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.UserCredentials
import java.util.UUID

class JellyfinMusicServerFactory(
	private val context: Context,
	private val okHttpClient: OkHttpClient,
	private val radioDao: RadioDao,
	private val accountStore: AccountStore
) : RemoteMusicServerFactory {

	private val clientInfo by lazy {
		ClientInfo(
			name = "Navic",
			version = BuildConfig.VERSION_NAME.removePrefix("v")
		)
	}

	private fun jellyfin(client: OkHttpClient) = createJellyfin {
		context = this@JellyfinMusicServerFactory.context
		clientInfo = this@JellyfinMusicServerFactory.clientInfo
		apiClientFactory = OkHttpFactory(client)
	}

	private val jellyfin by lazy { jellyfin(okHttpClient) }

	override fun create(baseUrl: String, authorization: AuthorizationData): MusicServer {
		val jellyfinToken = authorization as? AuthorizationData.JellyfinToken
		val userIdString =
			jellyfinToken?.userId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

		var api: ApiClient? = null
		val retryingClient = okHttpClient.newBuilder()
			.addInterceptor { chain ->
				val response = chain.proceed(chain.request())
				if (response.code != 401) return@addInterceptor response

				// the stored token was revoked or expired: log in again and replay once
				val freshToken = runBlocking { refreshToken() } ?: return@addInterceptor response
				response.close()
				api?.update(accessToken = freshToken)

				val retry = chain.request().newBuilder()
					.header(
						"Authorization",
						AuthorizationHeaderBuilder.buildHeader(
							clientName = api?.clientInfo?.name ?: clientInfo.name,
							clientVersion = api?.clientInfo?.version ?: clientInfo.version,
							deviceId = api?.deviceInfo?.id.orEmpty(),
							deviceName = api?.deviceInfo?.name.orEmpty(),
							accessToken = freshToken
						)
					)
					.build()
				chain.proceed(retry)
			}
			.build()

		val apiClient = jellyfin(retryingClient).createApi(
			baseUrl = baseUrl,
			accessToken = jellyfinToken?.accessToken
		)
		api = apiClient

		return JellyfinMusicServer(
			api = apiClient,
			baseUrl = baseUrl,
			userId = UUID.fromString(userIdString),
			radioServer = DatabaseRadioServer(radioDao)
		)
	}

	private suspend fun refreshToken(): String? {
		val account = accountStore.activeAccount ?: return null
		val credentials = account.credentials() as? UserCredentials.Password ?: return null
		val refreshed = runCatching {
			authenticate(account.baseUrl, credentials, ServerType.JELLYFIN)
		}.getOrNull() as? AuthorizationData.JellyfinToken ?: return null

		accountStore.updateJellyfinAuthorization(
			account.id,
			refreshed.accessToken,
			refreshed.userId
		)
		return refreshed.accessToken
	}

	override suspend fun authenticate(
		baseUrl: String,
		credentials: UserCredentials,
		serverType: ServerType
	): AuthorizationData {
		val jellyfinCredentials = credentials as? UserCredentials.Password
			?: throw IllegalArgumentException("Jellyfin factory requires Jellyfin credentials")
		val apiClient = jellyfin.createApi(baseUrl = baseUrl)
		val authApi = AuthenticationApi(apiClient)

		val authResult = try {
			authApi.authenticateUserByName(
				data = org.jellyfin.sdk.model.api.AuthenticateUserByName(
					username = jellyfinCredentials.username,
					pw = jellyfinCredentials.password
				)
			).content
		} catch (e: InvalidStatusException) {
			if (e.status == 401 || e.status == 400 || e.status == 403) {
				throw InvalidCredentialsException("Invalid Jellyfin username or password", e)
			}
			throw ServerException("Jellyfin server returned HTTP ${e.status}", e)
		} catch (e: InvalidContentException) {
			throw InvalidCredentialsException("Invalid response from server or wrong credentials", e)
		} catch (e: ApiClientException) {
			throw ServerException("Failed to authenticate with Jellyfin server", e)
		} catch (e: Exception) {
			if (e is InvalidCredentialsException || e is ServerException) throw e
			throw ServerException("Failed to authenticate with Jellyfin server", e)
		}

		val token = authResult.accessToken ?: throw InvalidCredentialsException("No access token returned from Jellyfin")
		val userId = authResult.user?.id ?: throw InvalidCredentialsException("No user ID returned from Jellyfin")

		return AuthorizationData.JellyfinToken(
			accessToken = token,
			userId = userId.toString()
		)
	}
}
