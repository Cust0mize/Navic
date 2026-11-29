/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import paige.navic.domain.manager.session.account.Account
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.domain.model.DomainUser
import paige.navic.domain.server.AuthMethod
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.ChatServer
import paige.navic.domain.server.CommandFlowServer
import paige.navic.domain.server.InvalidCredentialsException
import paige.navic.domain.server.LibraryIndexer
import paige.navic.domain.server.MusicProvider
import paige.navic.domain.server.MusicProviderFactory
import paige.navic.domain.server.MusicServer
import paige.navic.domain.server.PlaylistCoverServer
import paige.navic.domain.server.RadioServer
import paige.navic.domain.server.RemoteMusicServerFactory
import paige.navic.domain.server.ScrobbleProvider
import paige.navic.domain.server.ServerFeature
import paige.navic.domain.server.ServerInfo
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.ShareServer
import paige.navic.domain.server.UserCredentials
import paige.navic.preferences.PreferenceManager
import paige.navic.util.Logger
import paige.navic.util.TTLLruCache
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit

sealed interface SessionState {
	data object Unauthenticated : SessionState
	data object Restoring : SessionState
	data class Authenticated(
		val currentUser: DomainUser?,
		val serverInfo: ServerInfo?
	) : SessionState
}

class SessionManager(
	private val accountStore: AccountStore,
	private val preferenceManager: PreferenceManager,
	private val providerFactory: MusicProviderFactory,
	private val remoteFactory: RemoteMusicServerFactory
) {
	val ttlLruCache = TTLLruCache<String, String>(
		maxSize = 500,
		defaultTtlMillis = 30.minutes.toLong(DurationUnit.MILLISECONDS)
	)

	private companion object {
		const val TAG = "SessionManager"
	}

	val accounts: StateFlow<List<Account>> = accountStore.accounts

	val activeAccountId: String?
		get() = accountStore.activeAccountId

	private val hasStoredCredentials: Boolean
		get() = accountStore.activeAccount?.hasCredentials == true

	private val _state = MutableStateFlow(
		if (hasStoredCredentials) SessionState.Restoring else SessionState.Unauthenticated
	)
	val sessionState: StateFlow<SessionState> = _state.asStateFlow()

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	val username: String
		get() = accountStore.activeAccount?.username.orEmpty()

	val instanceUrl: String
		get() = accountStore.activeAccount?.baseUrl.orEmpty()

	private fun createProvider(account: Account?): MusicProvider = providerFactory.create(
		baseUrl = account?.baseUrl.orEmpty(),
		authorization = account?.authorization() ?: AuthorizationData.SubsonicUsername("", "")
	)

	var provider: MusicProvider = createProvider(accountStore.activeAccount)
		private set

	val server: MusicServer?
		get() = provider as? MusicServer

	val indexer: LibraryIndexer?
		get() = provider as? LibraryIndexer

	val chat: ChatServer?
		get() = provider as? ChatServer

	val shares: ShareServer?
		get() = provider as? ShareServer

	val radio: RadioServer?
		get() = provider as? RadioServer

	val playlistCovers: PlaylistCoverServer?
		get() = provider as? PlaylistCoverServer

	val commandFlow: CommandFlowServer?
		get() = provider as? CommandFlowServer

	init {
		val account = accountStore.activeAccount
		if (account != null && account.hasCredentials) {
			scope.launch {
				try {
					restore(account)
				} catch (e: InvalidCredentialsException) {
					// keep the account so its cache and downloads survive a rejected login
					Logger.e(TAG, "Credentials invalid, signing out", e)
					signOut()
				} catch (e: Exception) {
					Logger.w(TAG, "Failed to reach server during restoration, treating as offline authenticated", e)
					_state.value = SessionState.Authenticated(
						currentUser = null,
						serverInfo = null
					)
				}
			}
		}
	}

	private suspend fun restore(account: Account) {
		val authorization = account.authorization() ?: run {
			signOut()
			return
		}
		val provider = providerFactory.create(
			baseUrl = account.baseUrl,
			authorization = authorization
		)
		val serverInfo = provider.serverInfo()
		Logger.i(TAG, "Ping result: $serverInfo")
		val user = provider.currentUser()

		this.provider = provider
		_state.value = SessionState.Authenticated(
			currentUser = user,
			serverInfo = serverInfo
		)
	}

	suspend fun login(
		instanceUrl: String,
		credentials: UserCredentials,
		serverType: ServerType
	): Account {
		val authorization = remoteFactory.authenticate(instanceUrl, credentials, serverType)
		val provider = providerFactory.create(instanceUrl, authorization)

		val serverInfo = provider.serverInfo()
		Logger.i(TAG, "Ping result: $serverInfo")

		val user = provider.currentUser()

		val account = accountStore.upsert(
			Account(
				id = UUID.randomUUID().toString(),
				baseUrl = instanceUrl,
				serverType = when (authorization) {
					is AuthorizationData.JellyfinToken -> ServerType.JELLYFIN
					is AuthorizationData.NavidromeToken -> ServerType.NAVIDROME
					else -> ServerType.SUBSONIC
				},
				authMethod = when (authorization) {
					is AuthorizationData.SubsonicApiKey -> AuthMethod.ApiKey
					else -> AuthMethod.Token
				},
				username = when (authorization) {
					is AuthorizationData.SubsonicUsername -> authorization.username
					is AuthorizationData.SubsonicToken -> authorization.username
					is AuthorizationData.NavidromeToken -> authorization.username
					else -> user.username
				},
				password = (authorization as? AuthorizationData.SubsonicUsername)?.password.orEmpty(),
				apiKey = (authorization as? AuthorizationData.SubsonicApiKey)?.apiKey.orEmpty(),
				jellyfinToken = (authorization as? AuthorizationData.JellyfinToken)?.accessToken.orEmpty(),
				jellyfinUserId = (authorization as? AuthorizationData.JellyfinToken)?.userId.orEmpty(),
				navidromeToken = (authorization as? AuthorizationData.NavidromeToken)?.token.orEmpty(),
				navidromeSubsonicToken = (authorization as? AuthorizationData.NavidromeToken)?.subsonicToken.orEmpty(),
				navidromeSubsonicSalt = (authorization as? AuthorizationData.NavidromeToken)?.subsonicSalt.orEmpty()
			)
		)

		// never change the active account here: a different account means different
		// databases and directories, which the caller applies by switching and restarting
		if (account.id == accountStore.activeAccountId) {
			this.provider = provider
			_state.value = SessionState.Authenticated(
				currentUser = user,
				serverInfo = serverInfo
			)
		}

		return account
	}

	suspend fun login(instanceUrl: String, authorization: AuthorizationData, serverType: ServerType): Account {
		val provider = providerFactory.create(instanceUrl, authorization)
		val serverInfo = provider.serverInfo()
		val user = provider.currentUser()

		val localAuthorization = authorization as? AuthorizationData.LocalFolders
		val localFolders = localAuthorization?.folderUris.orEmpty()
		val account = accountStore.upsert(
			Account(
				id = UUID.randomUUID().toString(),
				baseUrl = instanceUrl,
				serverType = serverType,
				localFolderUris = localFolders,
				syncM3uPlaylists = localAuthorization?.syncM3uPlaylists ?: true
			)
		)

		if (account.id == accountStore.activeAccountId) {
			this.provider = provider
			_state.value = SessionState.Authenticated(
				currentUser = user,
				serverInfo = serverInfo
			)
		}

		return account
	}

	fun signOut() {
		ttlLruCache.clear()
		_state.value = SessionState.Unauthenticated
	}

	/**
	 * Points the session at another saved account. Data paths only change on the
	 * next process start, so callers restart the app afterwards.
	 */
	fun setActiveAccount(id: String) {
		accountStore.setActive(id)
		provider = createProvider(accountStore.activeAccount)
		ttlLruCache.clear()
	}

	fun removeAccount(id: String) {
		val wasActive = accountStore.activeAccountId == id
		accountStore.remove(id)
		if (!wasActive) return

		provider = createProvider(accountStore.activeAccount)
		ttlLruCache.clear()

		val active = accountStore.activeAccount
		_state.value = if (active != null && active.hasCredentials) {
			SessionState.Restoring
		} else {
			SessionState.Unauthenticated
		}
	}

	fun refreshClient() {
		provider = createProvider(accountStore.activeAccount)
	}

	fun updateLocalFolders(folderUris: List<String>) {
		val account = accountStore.activeAccount ?: return
		if (account.serverType != ServerType.LOCAL) return
		accountStore.updateLocalFolders(account.id, folderUris)
		refreshClient()
	}

	fun updateLocalM3uPlaylists(enabled: Boolean) {
		val account = accountStore.activeAccount ?: return
		if (account.serverType != ServerType.LOCAL) return
		accountStore.updateLocalM3uPlaylists(account.id, enabled)
		refreshClient()
	}

	fun updateLocalLibrary(folderUris: List<String>, syncM3uPlaylists: Boolean) {
		val account = accountStore.activeAccount ?: return
		if (account.serverType != ServerType.LOCAL) return
		accountStore.updateLocalFolders(account.id, folderUris)
		accountStore.updateLocalM3uPlaylists(account.id, syncM3uPlaylists)
		refreshClient()
	}

	fun getAvatarUrl(account: Account): String? {
		val username = account.username?.takeIf(String::isNotBlank) ?: return null
		val authorization = account.authorization() ?: return null
		return providerFactory.create(account.baseUrl, authorization).getAvatarUrl(username)
	}

	fun updateInstanceUrl(url: String) {
		val rawUrl = url.trim().removeSuffix("/")
		val formattedUrl = if (rawUrl.startsWith("https://") || rawUrl.startsWith("http://")) {
			rawUrl
		} else {
			"https://$rawUrl"
		}
		val account = accountStore.activeAccount ?: return
		if (formattedUrl.isNotBlank() && formattedUrl != account.baseUrl) {
			accountStore.updateBaseUrl(account.id, formattedUrl)
			refreshClient()
		}
	}

	fun getCoverArtUrl(coverArtId: String): String {
		return provider.getCoverArtUrl(
			coverArtId,
			size = "${preferenceManager.coverArtQuality.value}"
		)
	}

}

fun DomainUser.hasRole(role: String): Boolean {
	return this.roles.contains(role)
}

fun DomainUser.canShare(): Boolean {
	return this.hasRole("share")
}

fun SessionManager.canUserShare(): Boolean {
	return (sessionState.value as? SessionState.Authenticated)?.currentUser?.canShare() == true
}

fun SessionManager.getUser(): DomainUser? {
	return (sessionState.value as? SessionState.Authenticated)?.currentUser
}

fun SessionManager.getServerInfo(): ServerInfo? {
	return (sessionState.value as? SessionState.Authenticated)?.serverInfo
}

fun SessionManager.isNavidrome(): Boolean {
	return this.getServerInfo()?.type == ServerType.NAVIDROME
}

fun SessionManager.isJellyfin(): Boolean {
	return this.getServerInfo()?.type == ServerType.JELLYFIN
}

fun SessionManager.isLocal(): Boolean {
	return this.getServerInfo()?.type == ServerType.LOCAL
}

fun SessionManager.supportsFeature(feature: ServerFeature): Boolean {
	return this.getServerInfo()?.features?.contains(feature) == true
}

fun SessionManager.supportsTranscoding(): Boolean {
	return this.server != null
}

fun SessionManager.supportsDownloads(): Boolean {
	return this.server != null
}

fun SessionManager.supportsPlaySubmission(): Boolean {
	return this.provider is ScrobbleProvider
}

fun SessionManager.supportsRatings(): Boolean {
	return this.server != null
}
