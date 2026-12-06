/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.session

import android.content.Context
import androidx.annotation.StringRes
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import paige.navic.R
import paige.navic.core.common.util.Logger
import paige.navic.database.dao.AlbumDao
import paige.navic.database.dao.PendingScrobbleDao
import paige.navic.database.dao.SyncActionDao
import paige.navic.database.entity.SyncActionEntity
import paige.navic.database.entity.SyncActionType
import paige.navic.domain.model.state.SyncUiState
import paige.navic.domain.server.EntitySyncStatus
import paige.navic.domain.sync.SyncActionQueue
import paige.navic.domain.work.LibrarySyncWorker
import paige.navic.domain.work.SyncActionWorker
import paige.navic.domain.work.WorkKeys
import paige.navic.domain.work.WorkNames
import paige.navic.preferences.AccountSettings
import java.util.concurrent.TimeUnit
import kotlin.time.Instant

data class SyncState(
	val workState: WorkInfo.State? = null,
	val entity: EntitySyncStatus? = null,
	@StringRes val message: Int = R.string.info_status_idle,
	val amount: Int = 0,
	val total: Int? = null,
	val progress: Float = 0f,
	val error: String? = null
) {
	val isSyncing: Boolean
		get() = workState in ACTIVE_STATES

	val isRunning: Boolean
		get() = workState == WorkInfo.State.RUNNING

	val isQueued: Boolean
		get() = workState in QUEUED_STATES

	val isCompleted: Boolean
		get() = workState == WorkInfo.State.SUCCEEDED

	val isFailed: Boolean
		get() = workState == WorkInfo.State.FAILED

	val isCancelled: Boolean
		get() = workState == WorkInfo.State.CANCELLED

	val isIndeterminate: Boolean
		get() = total == null || total <= 0

	companion object {
		private val ACTIVE_STATES = setOf(
			WorkInfo.State.ENQUEUED,
			WorkInfo.State.BLOCKED,
			WorkInfo.State.RUNNING
		)

		private val QUEUED_STATES = setOf(
			WorkInfo.State.ENQUEUED,
			WorkInfo.State.BLOCKED
		)
	}
}

class SyncManager(
	context: Context,
	private val syncDao: SyncActionDao,
	private val albumDao: AlbumDao,
	private val pendingScrobbleDao: PendingScrobbleDao,
	private val sessionManager: SessionManager,
	private val accountSettings: AccountSettings,
) : SyncActionQueue {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val workManager = WorkManager.getInstance(context)

	private val manualSyncFlow =
		workManager.getWorkInfosForUniqueWorkFlow(WorkNames.LIBRARY_SYNC_MANUAL)

	private val periodicSyncFlow =
		workManager.getWorkInfosForUniqueWorkFlow(WorkNames.LIBRARY_SYNC_PERIODIC)

	val syncState: StateFlow<SyncState> = combine(
		manualSyncFlow,
		periodicSyncFlow
	) { manual, periodic ->
		val work = selectSyncWork(manual, periodic)

		if (work == null) {
			SyncState()
		} else {
			val data = work.progress
			val output = work.outputData

			SyncState(
				workState = work.state,
				entity = data.getString(WorkKeys.ENTITY)?.let { name ->
					runCatching {
						EntitySyncStatus.valueOf(name)
					}.getOrNull()
				},
				message = data.getInt(
					WorkKeys.MESSAGE,
					R.string.info_status_idle
				),
				amount = data.getInt(WorkKeys.AMOUNT, 0),
				total = data.getInt(WorkKeys.TOTAL, -1)
					.takeIf { it >= 0 },
				progress = data.getFloat(
					WorkKeys.PROGRESS,
					0f
				).coerceIn(0f, 1f),
				error = data.getString(WorkKeys.ERROR)
					?: output.getString(WorkKeys.ERROR)
			)
		}
	}.stateIn(
		scope = scope,
		started = SharingStarted.WhileSubscribed(5000),
		initialValue = SyncState()
	)

	val syncUiState: StateFlow<SyncUiState> = syncState
		.map { state ->
			if (state.isSyncing) {
				SyncUiState.Syncing(
					state.progress,
					state.message
				)
			} else {
				SyncUiState.Idle
			}
		}
		.stateIn(
			scope = scope,
			started = SharingStarted.WhileSubscribed(5000),
			initialValue = SyncUiState.Idle
		)

	init {
		scope.launch {
			sessionManager.sessionState
				.filterIsInstance<SessionState.Authenticated>()
				.collect {
					startPeriodicSync()
					schedulePendingActions()
				}
		}
	}

	private fun selectSyncWork(
		manual: List<WorkInfo>,
		periodic: List<WorkInfo>
	): WorkInfo? {
		val all = manual + periodic

		all.firstOrNull {
			it.state == WorkInfo.State.RUNNING
		}?.let { return it }

		manual.firstOrNull {
			it.state == WorkInfo.State.ENQUEUED ||
				it.state == WorkInfo.State.BLOCKED
		}?.let { return it }

		periodic.firstOrNull {
			it.state == WorkInfo.State.BLOCKED
		}?.let { return it }

		return manual.lastOrNull {
			it.state in TERMINAL_STATES
		}
	}

	fun startPeriodicSync(syncImmediately: Boolean = true) {
		if (sessionManager.sessionState.value !is SessionState.Authenticated) return

		schedulePeriodicWork()

		if (!syncImmediately) return

		scope.launch {
			val isLocal = sessionManager.indexer != null

			if (
				isLocal ||
				albumDao.getAlbumCount() == 0 ||
				accountSettings.lastFullSyncTime <= 0L
			) {
				Logger.i(
					"SyncManager",
					"Syncing now because we haven't synced before"
				)

				enqueueManualSync(
					force = false,
					policy = ExistingWorkPolicy.KEEP
				)
			}
		}
	}

	private fun schedulePeriodicWork() {
		Logger.i("SyncManager", "Scheduling periodic sync.")

		val request =
			PeriodicWorkRequestBuilder<LibrarySyncWorker>(15, TimeUnit.MINUTES)
				.setConstraints(networkConstraints())
				.setInputData(
					workDataOf(
						WorkKeys.FORCE to false,
						WorkKeys.PERIODIC to true
					)
				)
				.setBackoffCriteria(
					BackoffPolicy.EXPONENTIAL,
					30,
					TimeUnit.SECONDS
				)
				.addTag(WorkNames.SYNC_TAG)
				.build()

		workManager.enqueueUniquePeriodicWork(
			WorkNames.LIBRARY_SYNC_PERIODIC,
			ExistingPeriodicWorkPolicy.UPDATE,
			request
		)
	}

	fun triggerManualSync() {
		if (sessionManager.sessionState.value !is SessionState.Authenticated) return

		schedulePeriodicWork()
		accountSettings.lastFullSyncTime = 0
		enqueueManualSync(force = true)
	}

	private fun enqueueManualSync(
		force: Boolean,
		policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
	) {
		val request = OneTimeWorkRequestBuilder<LibrarySyncWorker>()
			.setConstraints(networkConstraints())
			.setInputData(workDataOf(WorkKeys.FORCE to force))
			.setBackoffCriteria(
				BackoffPolicy.EXPONENTIAL,
				30,
				TimeUnit.SECONDS
			)
			.addTag(WorkNames.SYNC_TAG)
			.build()

		workManager.enqueueUniqueWork(
			WorkNames.LIBRARY_SYNC_MANUAL,
			policy,
			request
		)
	}

	fun stopPeriodicSync() {
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_PERIODIC)
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_MANUAL)
		workManager.cancelUniqueWork(WorkNames.SYNC_ACTIONS)
	}

	suspend fun stopPeriodicSyncAndWait() {
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_PERIODIC).await()
		workManager.cancelUniqueWork(WorkNames.LIBRARY_SYNC_MANUAL).await()
		workManager.cancelUniqueWork(WorkNames.SYNC_ACTIONS).await()
	}

	override fun enqueueAction(
		actionType: SyncActionType,
		itemId: String,
		time: Instant,
		content: String?
	) {
		if (sessionManager.server == null) return

		scope.launch {
			syncDao.enqueue(
				action = SyncActionEntity(
					actionType = actionType,
					itemId = itemId,
					content = content,
					time = time
				)
			)
			scheduleActionWorker()
		}
	}

	private fun schedulePendingActions() {
		scope.launch {
			if (syncDao.getPendingActions().isNotEmpty() || pendingScrobbleDao.count() > 0) {
				scheduleActionWorker()
			}
		}
	}

	override fun schedule() = scheduleActionWorker()

	private fun scheduleActionWorker() {
		val request = OneTimeWorkRequestBuilder<SyncActionWorker>()
			.setConstraints(networkConstraints())
			.setBackoffCriteria(
				BackoffPolicy.EXPONENTIAL,
				30,
				TimeUnit.SECONDS
			)
			.addTag(WorkNames.SYNC_ACTION_TAG)
			.build()

		workManager.enqueueUniqueWork(
			WorkNames.SYNC_ACTIONS,
			ExistingWorkPolicy.APPEND_OR_REPLACE,
			request
		)
	}

	private fun networkConstraints(): Constraints =
		if (sessionManager.indexer != null) {
			Constraints.NONE
		} else {
			Constraints.Builder()
				.setRequiredNetworkType(NetworkType.CONNECTED)
				.build()
		}

	private companion object {
		val TERMINAL_STATES = setOf(
			WorkInfo.State.SUCCEEDED,
			WorkInfo.State.FAILED,
			WorkInfo.State.CANCELLED
		)
	}
}
