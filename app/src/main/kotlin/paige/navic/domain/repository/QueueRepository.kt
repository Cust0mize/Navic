/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import paige.navic.database.entity.QueueSong
import java.util.concurrent.atomic.AtomicLong

class QueueRepository(
	private val store: QueueStore,
	private val songRepository: SongRepository
) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val mutex = Mutex()
	private val writeMutex = Mutex()
	private val writeVersion = AtomicLong(0)

	private val _ids = MutableStateFlow<List<String>>(emptyList())
	val ids: StateFlow<List<String>> = _ids.asStateFlow()

	private val _songs = MutableStateFlow<List<QueueSong>>(emptyList())
	val songs: StateFlow<List<QueueSong>> = _songs.asStateFlow()

	private val _shuffleEnabled = MutableStateFlow(false)
	private val _shuffleOrder = MutableStateFlow<List<Int>>(emptyList())

	@Volatile
	private var persistedIds: List<String>? = null

	// don't let the empty initial controller timeline wipe the saved queue before restore
	@Volatile
	private var ready = false

	@OptIn(ExperimentalCoroutinesApi::class)
	val pagingData: Flow<PagingData<QueueSong>> = combine(
		_ids,
		_shuffleEnabled,
		_shuffleOrder
	) { ids, enabled, order ->
		if (enabled && order.size == ids.size &&
			order.isNotEmpty() && order.toSet().size == ids.size &&
			order.all { it in ids.indices }
		) {
			order.map { ids[it] }
		} else {
			ids
		}
	}.flatMapLatest { queueIds ->
		if (queueIds.isEmpty()) {
			flowOf(PagingData.empty())
		} else {
			Pager(
				config = PagingConfig(pageSize = 30, enablePlaceholders = false)
			) {
				QueuePagingSource(queueIds, songRepository::getQueueSongsByIds)
			}.flow
		}
	}

	fun setShuffle(enabled: Boolean, order: List<Int>) {
		_shuffleEnabled.value = enabled
		_shuffleOrder.value = order
	}

	suspend fun load(): List<String> = mutex.withLock {
		if (persistedIds != null) return _ids.value

		val ids = store.readIds()

		persistedIds = ids
		_ids.value = ids
		_songs.value = resolve(ids)
		ids
	}

	// drops ids that no longer exist and keeps the current index and shuffle order in sync
	suspend fun loadRemapped(
		currentIndex: Int,
		shuffleOrder: List<Int>
	): RemappedQueue {
		val ids = load()
		val existing = songRepository.getExistingSongIds(ids)
		val remapped = remapToExisting(ids, currentIndex, shuffleOrder, existing)

		if (remapped.queueIds != ids) {
			persistedIds = remapped.queueIds
			_ids.value = remapped.queueIds
			persist(remapped.queueIds)
		}
		_songs.value = resolve(remapped.queueIds)
		return remapped
	}

	fun update(ids: List<String>, songs: List<QueueSong>) {
		// don't let the empty initial controller timeline wipe the queue loaded from disk
		if (!ready && ids.isEmpty()) return
		ready = true

		_ids.value = ids
		_songs.value = songs

		if (ids != persistedIds) {
			persistedIds = ids
			persist(ids)
		}
	}

	fun markReady() {
		ready = true
	}

	fun insert(at: Int, songs: List<QueueSong>) {
		if (songs.isEmpty()) return
		val ids = _ids.value
		val index = at.coerceIn(0, ids.size)
		val currentSongs = _songs.value
		update(
			ids.toMutableList().apply { addAll(index, songs.map { it.id }) },
			if (currentSongs.size == ids.size)
				currentSongs.toMutableList().apply { addAll(index, songs) }
			else currentSongs
		)
	}

	fun removeAt(index: Int) {
		val ids = _ids.value
		if (index !in ids.indices) return
		val songs = _songs.value
		update(
			ids.toMutableList().apply { removeAt(index) },
			if (songs.size == ids.size) songs.toMutableList().apply { removeAt(index) }
			else songs
		)
	}

	fun move(from: Int, to: Int) {
		val ids = _ids.value
		if (from == to || from !in ids.indices || to !in ids.indices) return
		val songs = _songs.value
		update(
			ids.toMutableList().apply { add(to, removeAt(from)) },
			if (songs.size == ids.size) songs.toMutableList().apply { add(to, removeAt(from)) }
			else songs
		)
	}

	fun clear() {
		_ids.value = emptyList()
		_songs.value = emptyList()
		persistedIds = emptyList()
		ready = true
		val version = writeVersion.incrementAndGet()
		scope.launch {
			writeMutex.withLock {
				if (version == writeVersion.get()) store.clear()
			}
		}
	}

	suspend fun resolve(ids: List<String>): List<QueueSong> {
		if (ids.isEmpty()) return emptyList()
		val byId = songRepository.getQueueSongsByIds(ids.distinct()).associateBy { it.id }
		return ids.mapNotNull(byId::get)
	}

	private fun persist(ids: List<String>) {
		val version = writeVersion.incrementAndGet()
		scope.launch {
			writeMutex.withLock {
				if (version != writeVersion.get()) return@withLock
				store.writeIds(ids)
			}
		}
	}
}

class RemappedQueue(
	val queueIds: List<String>,
	val currentIndex: Int,
	val shuffleOrder: List<Int>
)

internal fun remapToExisting(
	queueIds: List<String>,
	currentIndex: Int,
	shuffleOrder: List<Int>,
	existing: Set<String>
): RemappedQueue {
	val kept = ArrayList<String>(queueIds.size)
	val remap = HashMap<Int, Int>()
	queueIds.forEachIndexed { oldIndex, id ->
		if (id in existing) {
			remap[oldIndex] = kept.size
			kept += id
		}
	}
	return RemappedQueue(
		queueIds = kept,
		currentIndex = remap[currentIndex] ?: -1,
		shuffleOrder = shuffleOrder.mapNotNull(remap::get)
			.takeIf { it.size == kept.size }
			.orEmpty()
	)
}
