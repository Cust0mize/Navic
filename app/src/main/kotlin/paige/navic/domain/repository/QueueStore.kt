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
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.util.JsonlLineFile
import paige.navic.util.Logger
import java.io.File

class QueueStore(
	private val context: Context,
	private val accountStore: AccountStore
) {
	private val json = Json {
		ignoreUnknownKeys = true
	}
	private val mutex = Mutex()
	private val semaphore = Semaphore(permits = 2)
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

	private val file: File
		get() = File(context.filesDir, "queue-${accountStore.activeAccountId ?: "anonymous"}.jsonl")

	suspend fun readIds(): List<String> = mutex.withLock {
		withContext(Dispatchers.IO) {
			runCatching {
				JsonlLineFile(file).readLines().mapNotNull { line ->
					runCatching { json.decodeFromString<QueueLine>(line).id }
						.onFailure { Logger.e(LoggerTag, "failed to read queue line", it) }
						.getOrNull()
						?.takeIf { it.isNotBlank() }
				}
			}.onFailure { Logger.e(LoggerTag, "failed to read queue", it) }
				.getOrDefault(emptyList())
		}
	}

	fun writeIds(ids: List<String>) {
		scope.launch {
			semaphore.withPermit {
				runCatching { JsonlLineFile(file).rewrite(ids.map(::encode)) }
					.onFailure { Logger.e(LoggerTag, "failed to write queue", it) }
			}
		}
	}

	fun clear() {
		scope.launch {
			semaphore.withPermit {
				runCatching { JsonlLineFile(file).clear() }
					.onFailure { Logger.e(LoggerTag, "failed to clear queue", it) }
			}
		}
	}

	private fun encode(id: String) =
		json.encodeToString(QueueLine.serializer(), QueueLine(id))

	private companion object {
		const val LoggerTag = "QueueStore"
	}
}

@Serializable
internal data class QueueLine(val id: String)
