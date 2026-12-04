/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import paige.navic.database.entity.QueueSong
import paige.navic.domain.model.queue.QueueState
import paige.navic.domain.model.queue.createShuffleOrder
import paige.navic.domain.model.queue.insertAfterInShuffleOrder
import paige.navic.domain.model.queue.insertIntoShuffleOrder
import paige.navic.domain.model.queue.isValidOrder
import paige.navic.domain.model.queue.moveInShuffleOrder
import paige.navic.domain.model.queue.removeFromShuffleOrder

class QueueRepository(
	private val store: QueueStore,
	private val songRepository: SongRepository
) {
	private val mutex = Mutex()

	private val _state = MutableStateFlow(QueueState())
	val state: StateFlow<QueueState> = _state.asStateFlow()

	// don't let the empty initial controller timeline wipe the saved queue before restore
	@Volatile
	private var ready = false

	@Volatile
	private var document: SavedQueue? = null

	@OptIn(ExperimentalCoroutinesApi::class)
	val pagingData: Flow<PagingData<QueueSong>> = _state
		.map { it.displayIds }
		.distinctUntilChanged()
		.flatMapLatest { queueIds ->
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

	fun markReady() {
		ready = true
	}

	fun rememberSongs(songs: List<QueueSong>) {
		if (songs.isEmpty()) return
		_state.update { it.copy(songsById = it.songsById + songs.associateBy { song -> song.id }) }
	}

	fun rememberSong(song: QueueSong) = rememberSongs(listOf(song))

	fun songForId(id: String): QueueSong? = _state.value.songsById[id]

	suspend fun load(): QueueState = mutex.withLock {
		val saved = document ?: store.read().also { document = it }
		if (_state.value.ids.isEmpty()) {
			_state.value = QueueState(
				ids = saved.ids,
				shuffleEnabled = saved.shuffleEnabled,
				shuffleOrder = saved.shuffleOrder
					.takeIf { saved.shuffleEnabled && it.isValidOrder(saved.ids.size) }
					.orEmpty()
			)
		}
		_state.value
	}

	suspend fun loadRemapped(currentIndex: Int): RemappedQueue = mutex.withLock {
		val saved = document ?: store.read().also { document = it }
		val existing = songRepository.getExistingSongIds(saved.ids)
		val remapped = remapToExisting(
			queueIds = saved.ids,
			currentIndex = currentIndex,
			shuffleEnabled = saved.shuffleEnabled,
			shuffleOrder = saved.shuffleOrder,
			existing = existing
		)

		ready = true
		document = SavedQueue(
			ids = remapped.queueIds,
			shuffleEnabled = remapped.shuffleEnabled,
			shuffleOrder = remapped.shuffleOrder
		)
		_state.value = QueueState(
			ids = remapped.queueIds,
			songsById = resolve(remapped.queueIds).associateBy { it.id },
			shuffleEnabled = remapped.shuffleEnabled,
			shuffleOrder = remapped.shuffleOrder
		)
		if (remapped.queueIds != saved.ids ||
			remapped.shuffleEnabled != saved.shuffleEnabled ||
			remapped.shuffleOrder != saved.shuffleOrder
		) {
			persist(_state.value)
		}
		remapped
	}

	fun syncShuffleStateOnly(
		shuffleEnabled: Boolean,
		shuffleOrder: List<Int>
	) {
		if (!ready) return

		val current = _state.value
		val order = when {
			!shuffleEnabled -> emptyList()
			shuffleOrder.isValidOrder(current.ids.size) -> shuffleOrder
			current.shuffleOrder.isValidOrder(current.ids.size) -> current.shuffleOrder
			else -> emptyList()
		}

		apply(
			current.copy(
				shuffleEnabled = shuffleEnabled,
				shuffleOrder = order
			)
		)
	}

	fun sync(
		ids: List<String>,
		songs: List<QueueSong>,
		shuffleEnabled: Boolean,
		shuffleOrder: List<Int>
	) {
		if (!ready && ids.isEmpty()) return
		ready = true

		val current = _state.value
		val idSet = ids.toHashSet()
		val mergedSongs = current.songsById.filterKeys { it in idSet } +
			songs.associateBy { it.id }
		val order = when {
			!shuffleEnabled -> emptyList()
			shuffleOrder.isValidOrder(ids.size) -> shuffleOrder
			current.shuffleOrder.isValidOrder(ids.size) -> current.shuffleOrder
			else -> emptyList()
		}

		apply(
			QueueState(
				ids = ids,
				songsById = mergedSongs,
				shuffleEnabled = shuffleEnabled,
				shuffleOrder = order
			)
		)
	}

	fun replace(ids: List<String>, songs: List<QueueSong>) {
		ready = true
		val shuffleEnabled = _state.value.shuffleEnabled
		apply(
			QueueState(
				ids = ids,
				songsById = songs.associateBy { it.id },
				shuffleEnabled = shuffleEnabled,
				shuffleOrder = if (shuffleEnabled) createShuffleOrder(ids.size, 0) else emptyList()
			)
		)
	}

	// restores an exact snapshot (clear queue undo)
	fun restore(state: QueueState) {
		ready = true
		apply(state)
	}

	fun insert(at: Int, songs: List<QueueSong>, anchor: Int? = null) {
		if (songs.isEmpty()) return
		ready = true

		val current = _state.value
		val index = at.coerceIn(0, current.ids.size)
		val ids = current.ids.toMutableList().apply { addAll(index, songs.map { it.id }) }
		val order = if (current.shuffleEnabled) {
			val base = current.orderOrCreate()
			if (anchor != null) {
				insertAfterInShuffleOrder(base, index, songs.size, anchor)
			} else {
				insertIntoShuffleOrder(base, index, songs.size)
			}
		} else {
			emptyList()
		}

		apply(
			current.copy(
				ids = ids,
				songsById = current.songsById + songs.associateBy { it.id },
				shuffleOrder = order
			)
		)
	}

	fun removeAt(index: Int) {
		val current = _state.value
		if (index !in current.ids.indices) return
		val order = if (current.shuffleEnabled) {
			removeFromShuffleOrder(current.orderOrCreate(), index)
		} else {
			emptyList()
		}
		apply(
			current.copy(
				ids = current.ids.toMutableList().apply { removeAt(index) },
				shuffleOrder = order
			)
		)
	}

	fun move(from: Int, to: Int) {
		val current = _state.value
		if (current.shuffleEnabled) {
			moveDisplay(from, to)
			return
		}
		if (from == to || from !in current.ids.indices || to !in current.ids.indices) return

		apply(
			current.copy(
				ids = current.ids.toMutableList().apply { add(to, removeAt(from)) },
				shuffleOrder = emptyList()
			)
		)
	}

	fun moveDisplay(from: Int, to: Int) {
		val current = _state.value
		if (!current.isShuffled) return
		apply(current.copy(shuffleOrder = moveInShuffleOrder(current.shuffleOrder, from, to)))
	}

	fun clear() {
		ready = true
		apply(QueueState())
	}

	suspend fun resolve(ids: List<String>): List<QueueSong> {
		if (ids.isEmpty()) return emptyList()
		val byId = songRepository.getQueueSongsByIds(ids.distinct()).associateBy { it.id }
		return ids.mapNotNull(byId::get)
	}

	private fun QueueState.orderOrCreate(): List<Int> =
		shuffleOrder.takeIf { it.isValidOrder(size) } ?: createShuffleOrder(size, 0)

	private fun apply(next: QueueState) {
		val current = _state.value
		_state.value = next
		if (next.ids != current.ids ||
			next.shuffleEnabled != current.shuffleEnabled ||
			next.shuffleOrder != current.shuffleOrder
		) {
			document = SavedQueue(
				ids = next.ids,
				shuffleEnabled = next.shuffleEnabled,
				shuffleOrder = next.shuffleOrder
			)
			persist(next)
		}
	}

	private fun persist(state: QueueState) {
		store.write(
			SavedQueue(
				ids = state.ids,
				shuffleEnabled = state.shuffleEnabled,
				shuffleOrder = state.shuffleOrder
			)
		)
	}
}

class RemappedQueue(
	val queueIds: List<String>,
	val currentIndex: Int,
	val shuffleEnabled: Boolean,
	val shuffleOrder: List<Int>
)

internal fun remapToExisting(
	queueIds: List<String>,
	currentIndex: Int,
	shuffleEnabled: Boolean,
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
		shuffleEnabled = shuffleEnabled,
		shuffleOrder = if (shuffleEnabled) {
			shuffleOrder.mapNotNull(remap::get)
				.takeIf { it.size == kept.size }
				.orEmpty()
		} else {
			emptyList()
		}
	)
}
