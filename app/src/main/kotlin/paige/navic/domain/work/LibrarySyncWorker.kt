/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.work

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import paige.navic.R
import paige.navic.core.common.util.Logger
import paige.navic.domain.manager.runtime.NotificationIds
import paige.navic.domain.manager.runtime.NotificationManager
import paige.navic.domain.server.EntitySyncStatus
import paige.navic.domain.server.SyncProgressMessage
import paige.navic.domain.server.SyncProgressStatus
import paige.navic.domain.sync.SyncCoordinator

class LibrarySyncWorker(
	context: Context,
	params: WorkerParameters,
	private val syncCoordinator: SyncCoordinator,
	private val notificationManager: NotificationManager
) : CoroutineWorker(context, params) {
	// maintain a strong reference to the sync job so it won't get GC'd out of nowhere
	private var workJob: Job? = null

	override suspend fun doWork(): Result {
		workJob = currentCoroutineContext()[Job]

		if (!syncCoordinator.isLoggedIn) return Result.success()

		val force = inputData.getBoolean(WorkKeys.FORCE, false)
		val isPeriodic = inputData.getBoolean(WorkKeys.PERIODIC, false)
		val showForeground = syncCoordinator.isFullSyncDue(force)

		var foregroundStarted = false
		var foregroundDenied = false

		suspend fun updateForeground(status: SyncProgressStatus.Running) {
			if (!showForeground || foregroundDenied) return
			if (!foregroundStarted && !isAppVisible()) return

			try {
				setForeground(createForegroundInfo(status))
				foregroundStarted = true
			} catch (e: IllegalStateException) {
				foregroundDenied = true
				Logger.w("LibrarySyncWorker", "foreground service denied", e)
			}
		}

		suspend fun updateProgress(status: SyncProgressStatus.Running) {
			val progress = status.progress.fraction ?: 0f

			val message = when (status.message) {
				SyncProgressMessage.Indexing -> R.string.info_syncing
				SyncProgressMessage.Saved -> R.string.info_syncing_saved
				SyncProgressMessage.Finished -> R.string.info_syncing_finished
			}

			setProgress(
				workDataOf(
					WorkKeys.PROGRESS to progress,
					WorkKeys.MESSAGE to message,
					WorkKeys.ENTITY to status.entity.name,
					WorkKeys.AMOUNT to status.progress.amount,
					WorkKeys.TOTAL to (status.progress.total ?: -1)
				)
			)

			updateForeground(status)
		}

		return try {
			var completed = false
			var failure: SyncProgressStatus.Failed? = null

			syncCoordinator.run(force).collect { status ->
				when (status) {
					SyncProgressStatus.Idle -> Unit

					is SyncProgressStatus.Running -> {
						updateProgress(status)
					}

					is SyncProgressStatus.Failed -> {
						failure = status
					}

					SyncProgressStatus.Completed -> {
						completed = true
					}
				}
			}

			when {
				failure != null -> {
					val error = failure

					Logger.e(
						"LibrarySyncWorker",
						"library sync failed",
						error?.throwable
					)

					retryOrFinish(
						isPeriodic = isPeriodic,
						error = error?.throwable?.message
					)
				}

				completed -> Result.success()

				else -> {
					Logger.e(
						"LibrarySyncWorker",
						"sync flow completed without a terminal status"
					)

					retryOrFinish(isPeriodic)
				}
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.e("LibrarySyncWorker", "library sync failed", e)
			retryOrFinish(isPeriodic, e.message)
		}
	}

	private fun isAppVisible() =
		ProcessLifecycleOwner.get().lifecycle.currentState
			.isAtLeast(Lifecycle.State.STARTED)

	private fun retryOrFinish(
		isPeriodic: Boolean,
		error: String? = null
	): Result {
		return when {
			runAttemptCount < 3 -> Result.retry()

			isPeriodic -> Result.success()

			else -> Result.failure(
				workDataOf(WorkKeys.ERROR to error)
			)
		}
	}

	private fun createForegroundInfo(
		status: SyncProgressStatus.Running
	): ForegroundInfo {
		val context = applicationContext
		val resources = context.resources
		val progress = status.progress
		val fraction = progress.fraction?.coerceIn(0f, 1f)

		val entityResource = when (status.entity) {
			EntitySyncStatus.ALBUM -> R.plurals.count_albums
			EntitySyncStatus.SONG -> R.plurals.count_songs
			EntitySyncStatus.PLAYLIST -> R.plurals.count_playlists
			EntitySyncStatus.ARTIST -> R.plurals.count_artists
			EntitySyncStatus.GENRE -> R.plurals.count_genres
			EntitySyncStatus.RADIO -> R.plurals.count_radios
		}

		val entityCount = resources.getQuantityString(
			entityResource,
			progress.amount,
			progress.amount
		)

		val details = if (progress.total != null) {
			"$entityCount (${progress.total} total)"
		} else {
			entityCount
		}

		val notification = notificationManager.createProgressNotification(
			id = NotificationIds.SYNC_LIBRARY,
			title = context.getString(R.string.notice_syncing_library),
			message = details,
			progress = fraction ?: 0f,
			indeterminate = fraction == null
		)

		return createForegroundInfo(notification)
	}

	private fun createForegroundInfo(
		notification: android.app.Notification
	): ForegroundInfo {
		return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			ForegroundInfo(
				NotificationIds.SYNC_LIBRARY,
				notification,
				ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
			)
		} else {
			ForegroundInfo(
				NotificationIds.SYNC_LIBRARY,
				notification
			)
		}
	}
}
