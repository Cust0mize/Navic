/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import paige.navic.core.common.util.Logger
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SessionState
import paige.navic.domain.repository.DbRepository
import paige.navic.domain.scrobble.ScrobbleService
import paige.navic.domain.server.EntitySyncProgress
import paige.navic.domain.server.EntitySyncStatus
import paige.navic.domain.server.SyncProgressStatus
import paige.navic.preferences.AccountSettings
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class SyncCoordinator(
	private val repository: DbRepository,
	private val actionProcessor: SyncActionProcessor,
	private val accountSettings: AccountSettings,
	private val sessionManager: SessionManager,
	private val scrobbleService: ScrobbleService
) {
	private val mutex = Mutex()
	private val fullSyncThreshold = 1.hours

	val isLoggedIn: Boolean
		get() = sessionManager.sessionState.value is SessionState.Authenticated

	fun isFullSyncDue(force: Boolean = false): Boolean {
		return force ||
			accountSettings.lastFullSyncTime <= 0L ||
			Clock.System.now() - Instant.fromEpochMilliseconds(
			accountSettings.lastFullSyncTime
		) > fullSyncThreshold
	}

	fun run(force: Boolean = false): Flow<SyncProgressStatus> = flow {
		mutex.withLock {
			scrobbleService.flushPending()

			if (!isLoggedIn) {
				emit(SyncProgressStatus.Completed)
				return@withLock
			}

			val actionResult = actionProcessor.processPending()

			val indexer = sessionManager.indexer
			val isLocal = indexer != null

			if (!isLocal && !isFullSyncDue(force)) {
				actionResult.fold(
					onSuccess = {
						emit(SyncProgressStatus.Completed)
					},
					onFailure = {
						emit(SyncProgressStatus.Failed(null, it))
					}
				)
				return@withLock
			}

			Logger.i("SyncCoordinator", "Starting full library pull...")

			try {
				if (indexer != null) {
					indexer.index().collect { progress ->
						emit(
							SyncProgressStatus.Running(
								entity = EntitySyncStatus.SONG,
								message = progress.message,
								progress = EntitySyncProgress(
									amount = (progress.progress * 100).toInt(),
									total = 100
								)
							)
						)
					}
				} else {
					repository.syncEverything().collect { status ->
						emit(status)
					}
				}

				accountSettings.lastFullSyncTime =
					Clock.System.now().toEpochMilliseconds()

				Logger.i("SyncCoordinator", "Full library sync complete.")

				emit(SyncProgressStatus.Completed)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Logger.e("SyncCoordinator", "couldn't sync library", e)
				emit(SyncProgressStatus.Failed(null, e))
			}
		}
	}

	suspend fun processActions(): Result<Unit> = mutex.withLock {
		if (!isLoggedIn) return@withLock Result.success(Unit)
		actionProcessor.processPending()
	}

	suspend fun awaitIdle() {
		mutex.withLock { }
	}
}
