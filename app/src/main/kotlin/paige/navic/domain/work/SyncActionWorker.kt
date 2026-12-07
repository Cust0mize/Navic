/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import paige.navic.core.common.util.Logger
import paige.navic.domain.scrobble.ScrobbleService
import paige.navic.domain.sync.SyncCoordinator

class SyncActionWorker(
	context: Context,
	params: WorkerParameters,
	private val syncCoordinator: SyncCoordinator,
	private val scrobbleService: ScrobbleService
) : CoroutineWorker(context, params) {
	override suspend fun doWork(): Result {
		return try {
			val scrobbles = scrobbleService.flushPending()
			if (scrobbles.isFailure) {
				Logger.e(
					"SyncActionWorker",
					"scrobble flush failed",
					scrobbles.exceptionOrNull()
				)
			}

			val result = syncCoordinator.processActions()

			if (result.isSuccess && scrobbles.isSuccess) {
				Result.success()
			} else {
				Logger.e("SyncActionWorker", "sync actions failed", result.exceptionOrNull())
				if (runAttemptCount < 5) Result.retry() else Result.failure()
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.e("SyncActionWorker", "sync actions failed", e)
			if (runAttemptCount < 5) Result.retry() else Result.failure()
		}
	}
}
