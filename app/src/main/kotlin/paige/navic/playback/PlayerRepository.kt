/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.R
import paige.navic.database.dao.AlbumDao
import paige.navic.database.entity.QueueSong
import paige.navic.database.entity.toDomainSong
import paige.navic.database.entity.toQueueSong
import paige.navic.domain.manager.playback.AudioGainManager
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SessionState
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.DomainExplicitStatus
import paige.navic.domain.model.DomainRadio
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongCollection
import paige.navic.domain.repository.PlayerStateRepository
import paige.navic.domain.repository.QueueRepository
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.exoplayer.ExoControllerHandler
import paige.navic.playback.exoplayer.ExoStateHolder
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.playback.exoplayer.toBareMediaItem
import paige.navic.playback.exoplayer.toMediaItem
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.core.PlayerUiState
import paige.navic.ui.core.SavedQueueSnapshot
import paige.navic.util.Logger
import java.util.WeakHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration


@androidx.annotation.OptIn(UnstableApi::class)
class PlayerRepository(
	private val stateRepository: PlayerStateRepository,
	private val queueRepository: QueueRepository,
	private val songRepository: SongRepository,
	private val downloadManager: DownloadManager,
	private val preferenceManager: PreferenceManager,
	private val audioGainManager: AudioGainManager,
	private val application: Application,
	private val albumDao: AlbumDao,
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager,
	private val streamCacheManager: StreamCacheManager,
	private val connectivityManager: ConnectivityManager
) {
	private val _uiState = MutableStateFlow(PlayerUiState())
	val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()
	val queue: StateFlow<List<QueueSong>> = queueRepository.songs
	private val scope = CoroutineScope(Dispatchers.Main)

	private val controllerFuture by lazy {
		MediaController.Builder(
			application,
			ExoStateHolder.newSessionToken(application)
		).buildAsync()
	}

	private val controller: MediaController?
		get() = controllerFuture
			.takeIf { it.isDone }
			?.let { runCatching { it.get() }.getOrNull() }

	private var controllerHandler: ExoControllerHandler? = null

	private val queueSongsById = WeakHashMap<String, QueueSong>()

	private fun rememberSongs(songs: List<QueueSong>) {
		songs.forEach { queueSongsById[it.id] = it }
	}

	private fun rememberCurrentSong(song: QueueSong) {
		queueSongsById[song.id] = song
	}

	private fun retainQueueSongs(ids: Collection<String>) {
		queueSongsById.keys.retainAll(ids.toSet())
	}

	// just because I hate writing boilerplate every single line
	private fun launch(
		context: CoroutineContext = Dispatchers.Main,
		block: suspend CoroutineScope.() -> Unit
	) {
		scope.launch(
			context = context,
			block = block
		)
	}

	init {
		connectService()
	}

	fun playNow(song: QueueSong) {
		playNowInternal(listOf(song), 0)
	}

	fun playNow(collection: DomainSongCollection, startIndex: Int = 0) {
		playNowInternal(
			(if (collection is DomainAlbum) collection.songs.sortedWith(
				compareBy(
					{ it.discNumber },
					{ it.trackNumber }
				)
			) else collection.songs).map { it.toQueueSong() },
			startIndex
		)
	}

	fun playNow(songs: List<QueueSong>, startIndex: Int = 0) {
		playNowInternal(songs, startIndex)
	}

	private var lastQueueSnapshot: SavedQueueSnapshot? = null
	private var isRestoring = false

	private fun playNowInternal(songs: List<QueueSong>, startIndex: Int) =
		launch {
			lastQueueSnapshot = null
			val index = startIndex.coerceIn(0, (songs.size - 1).coerceAtLeast(0))
			val items = withContext(Dispatchers.Default) { songs.map { it.toMediaItem() } }
			rememberSongs(songs)
			songs.getOrNull(index)?.let(::rememberCurrentSong)
			if (songs.isEmpty()) {
				queueSongsById.clear()
			}
			queueRepository.update(songs.map { it.id }, songs)

			controller?.let { player ->
				if (songs.isEmpty()) {
					player.clearMediaItems()
				} else {
					player.setMediaItems(items, index, 0L)
					player.prepare()
					player.play()
				}
			}
			checkAndAutoFillQueue()
		}

	fun togglePlay() {
		if (!uiState.value.isPaused) {
			pause()
		} else {
			resume()
		}
	}

	fun checkAndAutoFillQueue() {
		if (!preferenceManager.autoFillQueue) return

		val state = uiState.value
		if (state.queueSize == 0) return
		if (isRestoring) return

		val remainingCount = state.queueSize - state.activeIndex

		if (remainingCount <= 1) {
			launch {
				val randomSongs = songRepository.getRandomSongsList(1)
				appendQueueSongs(randomSongs, notify = false)
			}
		}
	}

	fun checkDuplicate(
		songId: String,
		preferenceManager: PreferenceManager
	): Boolean {
		return !preferenceManager.shushQueueDuplicateDialog &&
			queueRepository.ids.value.any { it == songId }
	}

	suspend fun restoreState(controller: MediaController) {
		sessionManager.sessionState.first { it is SessionState.Authenticated }

		val savedState = stateRepository.getSavedState()
		if (controller.mediaItemCount > 0) {
			queueRepository.markReady()
			controllerHandler?.updatePlaybackState()
			return
		}

		// filter out songs that no longer exist before building the timeline
		val restored = withContext(Dispatchers.IO) {
			queueRepository.loadRemapped(
				currentIndex = savedState.currentIndex,
				shuffleOrder = savedState.shuffleOrder
			)
		}
		if (restored.queueIds.isEmpty()) {
			controllerHandler?.updatePlaybackState()
			return
		}

		isRestoring = true

		val index = restored.currentIndex.takeIf { it in restored.queueIds.indices } ?: 0

		// resolve only what's needed to start, the rest is filled in by the controller
		val currentSong = restored.queueIds.getOrNull(index)?.let { id ->
			withContext(Dispatchers.IO) {
				songRepository.getQueueSongsByIds(listOf(id)).firstOrNull()
			}
		}
		currentSong?.let(::rememberCurrentSong)

		// only keep the saved position if the current song survived the remap
		val positionMs = if (restored.currentIndex >= 0) {
			val durationMs = currentSong?.duration?.inWholeMilliseconds ?: 0L
			(savedState.progress * durationMs).toLong().coerceAtLeast(0L)
		} else {
			0L
		}

		val mediaItems = withContext(Dispatchers.Default) {
			restored.queueIds.mapIndexed { itemIndex, id ->
				if (itemIndex == index && currentSong != null) currentSong.toMediaItem()
				else id.toBareMediaItem()
			}
		}

		_uiState.value = PlayerUiState(
			queueSize = restored.queueIds.size,
			currentSong = currentSong?.toDomainSong(),
			currentIndex = index,
			isPaused = true,
			isShuffleEnabled = savedState.isShuffleEnabled,
			shuffleOrder = restored.shuffleOrder,
			repeatMode = savedState.repeatMode,
			progress = savedState.progress,
			preservePitch = savedState.preservePitch,
			playbackSpeed = savedState.playbackSpeed,
			playbackBitrate = savedState.playbackBitrate,
			playbackBitDepth = savedState.playbackBitDepth,
			playbackSampleRate = savedState.playbackSampleRate,
			playbackMimeType = savedState.playbackMimeType,
			isTranscode = savedState.isTranscode
		)

		controller.apply {
			// anchor the restored song at the head of the generated shuffle order
			setMediaItems(mediaItems, index, 0L)

			this.shuffleModeEnabled = savedState.isShuffleEnabled
			this.repeatMode = savedState.repeatMode
			this.playbackParameters = PlaybackParameters(savedState.playbackSpeed)
		}
		queueRepository.setShuffle(savedState.isShuffleEnabled, restored.shuffleOrder)

		controller.seekTo(index, positionMs)
		controller.prepare()
		checkAndAutoFillQueue()

		// the controller fills the queue in progressively, only then persist it again
		launch {
			uiState.first { state ->
				val count = controller.mediaItemCount
				count > 0 &&
					state.queueSize == count &&
					queueRepository.songs.value.size == count
			}
			isRestoring = false
		}
	}

	private fun observeAndSaveState() = launch {
		uiState
			.distinctUntilChanged { old, new ->
				old.currentIndex == new.currentIndex &&
					old.queueSize == new.queueSize &&
					old.shuffleOrder == new.shuffleOrder &&
					old.isPaused == new.isPaused &&
					old.repeatMode == new.repeatMode &&
					old.isShuffleEnabled == new.isShuffleEnabled
			}
			.collect { state ->
				// don't persist a queue that is still being restored
				if (isRestoring) return@collect
				stateRepository.setState(state)
			}
	}

	private fun connectService() {
		controllerFuture.addListener(
			{ setupController() },
			MoreExecutors.directExecutor()
		)
	}

	private fun setupController() = launch {
		controller?.let { controller ->
			controller.addListener(
				ExoControllerHandler(
					context = application,
					controller = controller,
					state = _uiState,
					preferenceManager = preferenceManager,
					downloadManager = downloadManager,
					sessionManager = sessionManager,
					audioGainManager = audioGainManager,
					streamCacheManager = streamCacheManager,
					connectivityManager = connectivityManager,
					queueSongForId = queueSongsById::get,
					rememberSong = { rememberCurrentSong(it) },
					rememberQueueSongs = ::rememberSongs,
					retainQueueSongs = ::retainQueueSongs,
					albumDao = albumDao,
					songRepository = songRepository,
					queueRepository = queueRepository,
					requestAutoFill = ::checkAndAutoFillQueue
				).also {
					handler -> controllerHandler = handler
					restoreState(controller)
					observeAndSaveState()
				}
			)
			downloadManager.allDownloads.first()
		}
	}

	fun addToQueueSingle(song: QueueSong, notify: Boolean = true) {
		rememberSongs(listOf(song))
		if (uiState.value.queueSize == 0) rememberCurrentSong(song)
		controller?.let { player ->
			if (queueRepository.ids.value.size == player.mediaItemCount) {
				queueRepository.insert(player.mediaItemCount, listOf(song))
			}
			player.addMediaItem(song.toMediaItem())
		}
		if (notify) snackBarManager.notifyAddedToQueue()
	}

	fun appendQueue(collection: DomainSongCollection, notify: Boolean = true) = launch {
		val songs = withContext(Dispatchers.Default) {
			(if (collection is DomainAlbum) collection.songs.sortedWith(
				compareBy(
					{ it.discNumber },
					{ it.trackNumber }
				)
			) else collection.songs).map { it.toQueueSong() }
		}
		appendQueueSongs(songs, notify)
	}

	fun appendQueue(songs: List<QueueSong>, notify: Boolean = true) = launch {
		appendQueueSongs(songs, notify)
	}

	private suspend fun appendQueueSongs(songs: List<QueueSong>, notify: Boolean) {
		val items = withContext(Dispatchers.Default) { songs.map { it.toMediaItem() } }
		rememberSongs(songs)
		if (uiState.value.queueSize == 0) songs.firstOrNull()?.let(::rememberCurrentSong)
		controller?.let { player ->
			if (queueRepository.ids.value.size == player.mediaItemCount) {
				queueRepository.insert(player.mediaItemCount, songs)
			}
			player.addMediaItems(items)
		}
		if (notify) snackBarManager.notifyAddedToQueue()
	}

	fun removeFromQueue(index: Int) {
		val normalIndex = uiState.value.normalIndex(index)
		val player = controller
		if (player != null && queueRepository.ids.value.size == player.mediaItemCount) {
			queueRepository.removeAt(normalIndex)
		}
		player?.removeMediaItem(normalIndex)
	}

	fun moveQueueItem(fromIndex: Int, toIndex: Int) {
		val state = uiState.value
		if (fromIndex == toIndex ||
			fromIndex !in 0 until state.queueSize ||
			toIndex !in 0 until state.queueSize
		) return

		if (state.isShuffled) {
			controllerHandler?.moveOrder(fromIndex, toIndex)
		} else {
			val player = controller
			if (player != null && queueRepository.ids.value.size == player.mediaItemCount) {
				queueRepository.move(fromIndex, toIndex)
			}
			player?.moveMediaItem(fromIndex, toIndex)
		}
	}

	fun clearQueue() {
		val currentState = uiState.value
		val activeQueue = currentState.activeQueue(queueRepository.songs.value)
		if (activeQueue.isEmpty()) return

		val cappedSongs = if (activeQueue.size > 500) activeQueue.take(500) else activeQueue
		val cappedIndex = currentState.activeIndex.coerceIn(0, (cappedSongs.size - 1).coerceAtLeast(0))

		val snapshot = SavedQueueSnapshot(
			songs = cappedSongs,
			activeIndex = cappedIndex,
			progress = currentState.progress,
			isPaused = currentState.isPaused,
			isShuffleEnabled = currentState.isShuffleEnabled,
			currentSong = currentState.currentSong?.toQueueSong()
		)
		lastQueueSnapshot = snapshot

		if (activeQueue.size > 1) {
			val activeIndex = currentState.activeIndex.coerceIn(0, activeQueue.size - 1)
			val activeQueueSong = activeQueue[activeIndex]

			rememberCurrentSong(activeQueueSong)
			retainQueueSongs(listOf(activeQueueSong.id))

			val player = controller
			if (player != null) {
				val currentMediaIdx = player.currentMediaItemIndex
				val totalCount = player.mediaItemCount
				if (totalCount > 1 && currentMediaIdx in 0 until totalCount) {
					if (currentMediaIdx + 1 < totalCount) {
						player.removeMediaItems(currentMediaIdx + 1, totalCount)
					}
					if (currentMediaIdx > 0) {
						player.removeMediaItems(0, currentMediaIdx)
					}
				}
			}
			queueRepository.update(listOf(activeQueueSong.id), listOf(activeQueueSong))
		} else {
			controller?.clearMediaItems()
			queueSongsById.clear()
			queueRepository.clear()
		}

		snackBarManager.notifyWithAction(
			resource = R.string.notice_cleared_queue,
			actionLabelRes = R.string.action_undo,
			onAction = { _ -> restoreQueueState() }
		)
	}

	private fun restoreQueueState() = launch {
		val snapshot = lastQueueSnapshot ?: return@launch
		lastQueueSnapshot = null

		val player = controller ?: return@launch
		rememberSongs(snapshot.songs)
		snapshot.currentSong?.let(::rememberCurrentSong)
		queueRepository.update(snapshot.songs.map { it.id }, snapshot.songs)

		val items = withContext(Dispatchers.Default) {
			snapshot.songs.map { it.toMediaItem() }
		}

		val index = snapshot.activeIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))

		player.apply {
			setMediaItems(items, index, 0L)
			this.shuffleModeEnabled = snapshot.isShuffleEnabled
		}

		val songDurationMs = snapshot.songs.getOrNull(index)?.duration?.inWholeMilliseconds ?: 0L
		val positionMs = if (songDurationMs > 0) {
			(snapshot.progress * songDurationMs).toLong()
		} else {
			0L
		}

		player.seekTo(index, positionMs)
		player.prepare()
		if (!snapshot.isPaused) {
			player.play()
		}
		checkAndAutoFillQueue()
	}

	/**
	 * play song at specified timeline index
	 *
	 * @param index timeline index (that means the normal queue)
	 * @param restart whether playback should restart from the beginning,
	 * if the provided index doesn't differ from the current index
	 */
	fun playAt(index: Int, restart: Boolean = false) {
		val controller = controller ?: return
		if (controller.currentMediaItemIndex == index && !restart) return

		if (index in 0 until controller.mediaItemCount) {
			controller.seekTo(index, 0L)
			controller.play()
		}
	}

	fun playNextSingle(song: QueueSong) = launch {
		val player = controller ?: return@launch
		val item = song.toMediaItem()

		val insertAt = player.nextInsertIndex()
		rememberSongs(listOf(song))

		if (queueRepository.ids.value.size == player.mediaItemCount) {
			queueRepository.insert(insertAt, listOf(song))
		}
		val order = controllerHandler?.insertOrder(insertAt, 1)
		player.addMediaItem(insertAt, item)
		order?.let { controllerHandler?.pushOrder(it) }
		snackBarManager.notifyPlayNext()
	}

	fun playNext(collection: DomainSongCollection) = launch {
		val (items, newCollection) = withContext(Dispatchers.Default) {
			val songs =
				if (collection is DomainAlbum) collection.songs.sortedWith(
					compareBy(
						{ it.discNumber },
						{ it.trackNumber }
					)) else collection.songs
			val newCollection = songs.map { it.toQueueSong() }
			newCollection.map { it.toMediaItem() } to newCollection
		}
		val player = controller ?: return@launch
		val insertAt = player.nextInsertIndex()
		rememberSongs(newCollection)

		if (queueRepository.ids.value.size == player.mediaItemCount) {
			queueRepository.insert(insertAt, newCollection)
		}
		val order = controllerHandler?.insertOrder(insertAt, items.size)
		player.addMediaItems(insertAt, items)
		order?.let { controllerHandler?.pushOrder(it) }
		snackBarManager.notifyPlayNext()
	}

	private fun MediaController.nextInsertIndex(): Int {
		val current = currentMediaItemIndex
		if (current == C.INDEX_UNSET) return 0
		val next = currentTimeline.getNextWindowIndex(
			current,
			Player.REPEAT_MODE_OFF,
			shuffleModeEnabled
		)
		return if (next == C.INDEX_UNSET) mediaItemCount else next
	}

	fun playInstantMix(seed: QueueSong) = this@PlayerRepository.launch {
		val similar = songRepository.getSimilarSongs(seed.id).getOrElse {
			Logger.e("MediaPlayer", "Failed to fetch similar songs: ${it.message}")
			snackBarManager.notify(R.string.notice_instant_mix_failed)
			return@launch
		}
		val mix = similar.filter { it.id != seed.id }.map { it.toQueueSong() }
		if (mix.isEmpty()) {
			snackBarManager.notify(R.string.notice_instant_mix_empty)
			return@launch
		}
		playNowInternal(listOf(seed) + mix, 0)
	}

	fun playRadio(radio: DomainRadio) = launch {
		val radioId = "radio_${radio.name.hashCode()}"

		val dummyRadioSong = DomainSong(
			id = radioId,
			title = radio.name,
			artistName = "Live Radio",
			albumId = "radio_album",
			albumTitle = "Live Stream",
			duration = Duration.ZERO,
			trackNumber = 1,
			coverArtId = radio.coverArtId,
			artistId = "",
			parentId = "",
			comment = null,
			discNumber = null,
			isrc = emptyList(),
			year = null,
			genre = null,
			genres = emptyList(),
			moods = emptyList(),
			bpm = null,
			contributors = emptyList(),
			playCount = 0,
			userRating = 0,
			averageRating = null,
			bitRate = null,
			bitDepth = null,
			sampleRate = null,
			audioChannelCount = null,
			replayGain = null,
			fileSize = 0,
			fileExtension = "",
			mimeType = "",
			filePath = radio.streamUrl,
			starredAt = null,
			musicBrainzId = null,
			explicitStatus = DomainExplicitStatus.Unknown,
			artists = emptyList(),
			albumArtists = emptyList(),
			isExternal = false
		).toQueueSong()

		val mediaItem = MediaItem.Builder()
			.setUri(radio.streamUrl)
			.setMediaId("radio_${radio.name.hashCode()}")
			.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build())
			.build()

		rememberSongs(listOf(dummyRadioSong))
		rememberCurrentSong(dummyRadioSong)
		queueRepository.update(listOf(dummyRadioSong.id), listOf(dummyRadioSong))

		controller?.let { player ->
			player.stop()
			player.clearMediaItems()
			player.setMediaItem(mediaItem)
			player.prepare()
			player.play()
		}
	}

	fun pause() = launch(Dispatchers.Main.immediate) {
		controller?.pause()
	}

	fun resume() = launch(Dispatchers.Main.immediate) {
		val controller = controller ?: return@launch

		if (controller.playbackState == Player.STATE_ENDED) {
			controller.seekTo(0, 0L)
		}
		controller.play()
	}

	fun next() = launch(Dispatchers.Main.immediate) {
		if (controller?.hasNextMediaItem() == true) controller?.seekToNextMediaItem()
	}

	fun previous() = launch(Dispatchers.Main.immediate) {
		val controller = controller ?: return@launch
		if (controller.hasPreviousMediaItem() && controller.currentPosition <= 1000) {
			controller.seekToPreviousMediaItem()
		} else {
			controller.seekTo(0)
		}
	}

	fun toggleShuffle() {
		val controller = controller ?: return
		controller.shuffleModeEnabled = !controller.shuffleModeEnabled
	}

	fun setShuffle(mode: Boolean) {
		val controller = controller ?: return
		controller.shuffleModeEnabled = mode
	}

	fun toggleRepeat() {
		val controller = controller ?: return

		controller.repeatMode = when (controller.repeatMode) {
			Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
			Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
			else -> Player.REPEAT_MODE_OFF
		}
	}

	fun seek(normalized: Float) = launch(Dispatchers.Main.immediate) {
		controllerHandler?.seek(normalized)
	}

	fun seek(positionMs: Long) = launch(Dispatchers.Main.immediate) {
		controllerHandler?.seek(positionMs)
	}

	fun setPlaybackSpeed(value: Float) = launch {
		controllerHandler?.setPlaybackSpeed(value)
	}

	fun setPreservePitch(value: Boolean) = launch {
		controllerHandler?.setPreservePitch(value)
	}
}
