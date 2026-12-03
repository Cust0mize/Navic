/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.domain.manager.runtime.StorageManager
import paige.navic.domain.manager.session.account.Account
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.domain.server.AuthMethod
import paige.navic.domain.server.AuthorizationData
import paige.navic.domain.server.InvalidCredentialsException
import paige.navic.domain.server.ServerType
import paige.navic.domain.server.UserCredentials
import paige.navic.preferences.AccountSettings
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.core.LoginEvent
import paige.navic.ui.core.LoginField
import paige.navic.ui.core.LoginFormState
import paige.navic.ui.util.AddressUtil
import paige.navic.util.rebirth

class LoginManager(
	private val sessionManager: SessionManager,
	private val syncManager: SyncManager,
	private val downloadManager: DownloadManager,
	private val storageManager: StorageManager,
	private val accountStore: AccountStore,
	private val accountSettings: AccountSettings,
	private val preferenceManager: PreferenceManager,
	private val context: Context
) {
	val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val mainScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

	val instanceState = TextFieldState()
	val usernameState = TextFieldState()
	val passwordState = TextFieldState()

	var serverType by mutableStateOf<ServerType?>(null)

	var authMethod by mutableStateOf(AuthMethod.Token)

	var localFolderUris by mutableStateOf<List<String>>(emptyList())
		private set
	var localExcludedFolderUris by mutableStateOf<List<String>>(emptyList())
		private set
	var localSeparators by mutableStateOf(AuthorizationData.LocalFolders.DEFAULT_SEPARATORS)
		private set
	var syncM3uPlaylists by mutableStateOf(true)

	val hasLocalAccount: Boolean
		get() = accountStore.accounts.value.any { it.serverType == ServerType.LOCAL }

	fun setLocalFolders(uris: List<String>) {
		localFolderUris = uris.distinct()
	}

	fun setLocalExcludedFolders(uris: List<String>) {
		localExcludedFolderUris = uris.distinct()
	}

	fun updateLocalSeparators(value: String) {
		localSeparators = value
	}

	fun updateSyncM3uPlaylists(enabled: Boolean) {
		syncM3uPlaylists = enabled
	}

	fun selectServerType(type: ServerType) {
		if (serverType != type) {
			passwordState.clearText()
		}
		if (type == ServerType.LOCAL) {
			val account =
				accountStore.accounts.value.firstOrNull { it.serverType == ServerType.LOCAL }
			localFolderUris = account?.localFolderUris.orEmpty()
			localExcludedFolderUris = account?.localExcludedFolderUris.orEmpty()
			localSeparators = account?.localSeparators
				?: AuthorizationData.LocalFolders.DEFAULT_SEPARATORS
			syncM3uPlaylists = account?.syncM3uPlaylists ?: true
		}
		serverType = type
	}

	fun selectAuthMethod(method: AuthMethod) {
		if (authMethod != method) {
			passwordState.clearText()
		}
		authMethod = method
	}

	private val validationShown = MutableStateFlow(false)

	val formState: StateFlow<LoginFormState> = combine(
		snapshotFlow { instanceState.text.isBlank() },
		snapshotFlow { usernameState.text.isBlank() },
		snapshotFlow { passwordState.text.isBlank() },
		snapshotFlow { Pair(serverType, authMethod) },
		validationShown
	) { instanceBlank, usernameBlank, secretBlank, method, shown ->
		val (type, auth) = method
		val needsUsername = type == ServerType.JELLYFIN ||
			(type != null && auth == AuthMethod.Token)
		LoginFormState(
			instanceError = shown && instanceBlank,
			usernameError = shown && needsUsername && usernameBlank,
			passwordError = shown && secretBlank
		)
	}.stateIn(
		scope = mainScope,
		started = SharingStarted.WhileSubscribed(5_000),
		initialValue = LoginFormState()
	)


	private val _events = MutableSharedFlow<LoginEvent>(extraBufferCapacity = 1)
	val events: SharedFlow<LoginEvent> = _events.asSharedFlow()

	private var loginJob: Job? = null

	private fun normalizeUrl(url: String): String {
		val trimmed = url.trim().removeSuffix("/")
		return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
			trimmed
		} else {
			"https://$trimmed"
		}
	}

	suspend fun isLocalNetworkInstance(): Boolean {
		val host = AddressUtil.extractHostFromUri(instanceState.text.toString())
			?: return false

		return try {
			withContext(Dispatchers.IO) {
				AddressUtil.isAddressLocal(host)
			}
		} catch (_: Exception) {
			false
		}
	}

	fun fillFor(account: Account) {
		instanceState.setTextAndPlaceCursorAtEnd(account.baseUrl)
		usernameState.setTextAndPlaceCursorAtEnd(account.username.orEmpty())
		passwordState.clearText()
		account.serverType?.let(::selectServerType)
		selectAuthMethod(account.authMethod)
		localFolderUris = account.localFolderUris
		localExcludedFolderUris = account.localExcludedFolderUris
		localSeparators = account.localSeparators
		syncM3uPlaylists = account.syncM3uPlaylists
	}

	fun login() {
		validationShown.value = true

		val serverType = this@LoginManager.serverType ?: return
		val method = authMethod
		val url = instanceState.text.toString().trim().removeSuffix("/")
		val username = usernameState.text.toString()
		val secret = passwordState.text.toString().let {
			if (serverType != ServerType.JELLYFIN && method == AuthMethod.ApiKey) it.trim() else it
		}

		val requiresUsername = serverType != ServerType.LOCAL &&
			(serverType == ServerType.JELLYFIN || method == AuthMethod.Token)
		val invalidField = when {
			serverType == ServerType.LOCAL && localFolderUris.isEmpty() -> LoginField.LocalFolders
			serverType != ServerType.LOCAL && url.isBlank() -> LoginField.Instance
			requiresUsername && username.isBlank() -> LoginField.Username
			serverType != ServerType.LOCAL && secret.isBlank() -> LoginField.Password
			else -> null
		}

		if (invalidField != null) {
			_events.tryEmit(LoginEvent.ValidationFailed(invalidField))
			return
		}

		loginJob?.cancel()
		loginJob = scope.launch {
			val previousAccountId = sessionManager.activeAccountId

			val account = try {
				_events.tryEmit(LoginEvent.Loading)
				if (serverType == ServerType.LOCAL) {
					sessionManager.login(
						instanceUrl = "local",
						authorization = AuthorizationData.LocalFolders(
							folderUris = localFolderUris,
							syncM3uPlaylists = syncM3uPlaylists,
							excludedFolderUris = localExcludedFolderUris,
							separators = localSeparators
						),
						serverType = ServerType.LOCAL
					)
				} else {
					val instanceUrl = normalizeUrl(url)
					val credentials = when {
						method == AuthMethod.ApiKey ->
							UserCredentials.ApiKey(secret)

						else ->
							UserCredentials.Password(username, secret)
					}
					sessionManager.login(
						instanceUrl,
						credentials,
						serverType
					)
				}
			} catch (e: CancellationException) {
				throw e
			} catch (_: InvalidCredentialsException) {
				_events.tryEmit(LoginEvent.InvalidCredentials)
				return@launch
			} catch (e: Exception) {
				_events.tryEmit(LoginEvent.Error(e))
				return@launch
			}

			// a different account means different databases and directories, which
			// are only resolved on startup
			if (account.id != previousAccountId) {
				activate(account.id)
				return@launch
			}

			syncManager.startPeriodicSync()
			_events.tryEmit(LoginEvent.Success)
		}
	}

	fun cancelLogin() {
		val job = loginJob ?: return
		loginJob = null
		if (job.isActive) {
			job.cancel()
			_events.tryEmit(LoginEvent.Cancelled)
		}
	}

	fun switchAccount(accountId: String) {
		if (accountId == sessionManager.activeAccountId) return

		scope.launch {
			activate(accountId)
		}
	}

	fun removeAccount(accountId: String) {
		val isActive = accountId == sessionManager.activeAccountId

		scope.launch {
			if (isActive) {
				downloadManager.cancelAllActiveDownloadsAndWait()
			}

			storageManager.deleteAccountData(accountId)
			accountSettings.clearAccount(accountStore.keyPrefixFor(accountId))
			accountStore.queueDatabaseDeletion(accountId)
			sessionManager.removeAccount(accountId)

			if (isActive) {
				preferenceManager.lastFullSyncTime = 0
				context.rebirth()
			}
		}
	}

	private suspend fun activate(accountId: String) {
		downloadManager.cancelAllActiveDownloadsAndWait()
		preferenceManager.lastFullSyncTime = 0
		sessionManager.setActiveAccount(accountId)
		context.rebirth()
	}
}
