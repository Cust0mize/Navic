/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import paige.navic.core.common.util.JsonlLineFile
import paige.navic.core.common.util.Logger
import paige.navic.domain.manager.session.account.AccountStore
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class QueueStore(
	private val context: Context,
	private val accountStore: AccountStore
) {
	private val json = Json {
		ignoreUnknownKeys = true
	}
	private val mutex = Mutex()
	private val semaphore = Semaphore(permits = 1)
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val writeVersion = AtomicLong(0)

	private val file: File
		get() = File(context.filesDir, "queue-${accountStore.activeAccountId ?: "anonymous"}.jsonl")

	internal suspend fun read(): SavedQueue = mutex.withLock {
		withContext(Dispatchers.IO) {
			runCatching {
				JsonlLineFile(file).readLines().firstOrNull()
					?.let { json.decodeFromString<SavedQueue>(it) }
					?: SavedQueue()
			}.onFailure { Logger.e(TAG, "failed to read queue", it) }
				.getOrDefault(SavedQueue())
		}
	}

	internal fun write(saved: SavedQueue) {
		val version = writeVersion.incrementAndGet()
		scope.launch {
			semaphore.withPermit {
				if (version != writeVersion.get()) return@withPermit
				runCatching {
					JsonlLineFile(file).rewrite(
						listOf(json.encodeToString(SavedQueue.serializer(), saved))
					)
				}.onFailure { Logger.e(TAG, "failed to write queue", it) }
			}
		}
	}

	private companion object {
		const val TAG = "QueueStore"
	}
}

@Serializable
internal data class SavedQueue(
	val ids: List<String> = emptyList(),
	val shuffleEnabled: Boolean = false,
	val shuffleOrder: List<Int> = emptyList()
)
