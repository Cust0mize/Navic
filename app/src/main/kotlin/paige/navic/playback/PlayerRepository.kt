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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.R
import paige.navic.database.dao.AlbumDao
import paige.navic.domain.fcast.FCastConnectionState
import paige.navic.domain.fcast.FCastManager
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
import paige.navic.domain.repository.remapToExisting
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
	private val songRepository: SongRepository,
	private val downloadManager: DownloadManager,
	private val preferenceManager: PreferenceManager,
	private val audioGainManager: AudioGainManager,
	private val application: Application,
	private val albumDao: AlbumDao,
	private val sessionManager: SessionManager,
	private val snackBarManager: SnackBarManager,
	private val streamCacheManager: StreamCacheManager,
	private val connectivityManager: ConnectivityManager,
	val fcastManager: FCastManager
) {
	private val _uiState = MutableStateFlow(PlayerUiState())
	val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()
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

	private suspend fun getStreamUrlForSong(song: DomainSong): String? {
		return runCatching {
			if (song.id.startsWith("radio_")) {
				song.filePath
			} else {
				val maxBitrate = if (preferenceManager.isAdvancedTranscodingActive) {
					preferenceManager.customMaxBitrate.takeIf { it > 0 }
				} else {
					preferenceManager.streamingQualityWifi.bitrate.takeIf { it > 0 }
				}
				val format = if (preferenceManager.isAdvancedTranscodingActive) {
					preferenceManager.customFormat.takeIf { it.isNotBlank() }
				} else {
					preferenceManager.streamingQualityWifi.container
				}
				sessionManager.provider.getPlaybackStreamUrl(song.id, maxBitrate ?: 0, format)
			}
		}.getOrNull()
	}

	private var lastCastedSongId: String? = null
	private var fcastWasPlayingOrBuffering: Boolean = false

	fun castSongToFCast(song: DomainSong, resumePositionMs: Long = 0L) {
		lastCastedSongId = song.id
		launch {
			val streamUrl = getStreamUrlForSong(song) ?: return@launch
			fcastManager.playUrl(
				url = streamUrl,
				contentType = song.mimeType ?: "audio/mpeg",
				title = song.title,
				coverUrl = song.coverArtId?.let { sessionManager.getCoverArtUrl(it) },
				resumePositionSeconds = resumePositionMs / 1000.0
			)
			controller?.pause()
		}
	}

	init {
		connectService()
		launch {
			fcastManager.connectionState.collect { state ->
				when (state) {
					is FCastConnectionState.Connected -> {
						controller?.pause()
						lastCastedSongId = null
						fcastWasPlayingOrBuffering = false
						uiState.value.currentSong?.let { song ->
							castSongToFCast(song)
						}
					}
					is FCastConnectionState.Disconnected -> {
						controller?.pause()
						lastCastedSongId = null
						fcastWasPlayingOrBuffering = false
						_uiState.update { it.copy(isPaused = true, isLoading = false) }
					}
					else -> {}
				}
			}
		}
		launch {
			uiState.map { it.currentSong }
				.distinctUntilChanged()
				.collect { song ->
					if (song != null && fcastManager.connectionState.value is FCastConnectionState.Connected) {
						if (song.id != lastCastedSongId) {
							lastCastedSongId = song.id
							castSongToFCast(song)
						}
					}
				}
		}
		launch {
			fcastManager.playbackState.collect { fcastState ->
				if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
					val isPaused = fcastState.state != org.fcast.sender_sdk.PlaybackState.PLAYING
					val isLoading = fcastState.state == org.fcast.sender_sdk.PlaybackState.BUFFERING
					val progress = if (fcastState.durationSeconds > 0) {
						(fcastState.positionSeconds / fcastState.durationSeconds).toFloat().coerceIn(0f, 1f)
					} else {
						val songDurationSec = _uiState.value.currentSong?.duration?.inWholeSeconds ?: 0L
						if (songDurationSec > 0) {
							(fcastState.positionSeconds / songDurationSec).toFloat().coerceIn(0f, 1f)
						} else {
							_uiState.value.progress
						}
					}
					_uiState.update { current ->
						current.copy(
							isPaused = isPaused,
							isLoading = isLoading,
							progress = progress
						)
					}

					if (fcastState.state == org.fcast.sender_sdk.PlaybackState.PLAYING || fcastState.state == org.fcast.sender_sdk.PlaybackState.BUFFERING) {
						fcastWasPlayingOrBuffering = true
					} else if (fcastState.state == org.fcast.sender_sdk.PlaybackState.IDLE && fcastWasPlayingOrBuffering) {
						fcastWasPlayingOrBuffering = false
						val controller = controller
						val currentSong = _uiState.value.currentSong
						if (controller != null && currentSong != null) {
							when (controller.repeatMode) {
								Player.REPEAT_MODE_ONE -> {
									castSongToFCast(currentSong)
								}
								Player.REPEAT_MODE_ALL -> {
									if (controller.hasNextMediaItem()) {
										controller.seekToNextMediaItem()
									} else if (controller.mediaItemCount > 0) {
										controller.seekTo(0, 0L)
									}
								}
								else -> {
									if (controller.hasNextMediaItem()) {
										controller.seekToNextMediaItem()
									}
								}
							}
						}
					}
				} else {
					fcastWasPlayingOrBuffering = false
				}
			}
		}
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

			controller?.let { player ->
				if (songs.isEmpty()) {
					player.clearMediaItems()
				} else {
					player.setMediaItems(items, index, 0L)
					player.prepare()
					if (fcastManager.connectionState.value !is FCastConnectionState.Connected) {
						player.play()
					} else {
						player.pause()
					}
				}
			}
			checkAndAutoFillQueue()
		}

	fun togglePlay() {
		if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
			val fcastState = fcastManager.playbackState.value
			if (fcastState.state == org.fcast.sender_sdk.PlaybackState.PLAYING) {
				fcastManager.pause()
			} else {
				fcastManager.play()
			}
			return
		}
		if (!uiState.value.isPaused) {
			pause()
		} else {
			resume()
		}
	}

	fun checkAndAutoFillQueue() {
		if (!preferenceManager.autoFillQueue) return

		val state = uiState.value
		if (state.activeQueue.isEmpty()) return
		if (isRestoring) return

		val remainingCount = state.activeQueue.size - state.activeIndex

		if (remainingCount <= 1) {
			launch {
				val randomSongs = songRepository.getRandomSongsList(1)
				appendQueueInternal(randomSongs, notify = false)
			}
		}
	}

	fun checkDuplicate(
		songId: String,
		preferenceManager: PreferenceManager
	): Boolean {
		return !preferenceManager.shushQueueDuplicateDialog && uiState.value.queue.any { it.id == songId }
	}

	suspend fun restoreState(controller: MediaController) {
		sessionManager.sessionState.first { it is SessionState.Authenticated }

		val savedState = stateRepository.getSavedState()
		if (savedState.queueIds.isEmpty() || controller.mediaItemCount > 0) {
			controllerHandler?.updatePlaybackState()
			return
		}

		// filter out songs that no longer exist before building the timeline
		val restored = withContext(Dispatchers.IO) {
			savedState.remapToExisting(songRepository.getExistingSongIds(savedState.queueIds))
		}
		if (restored.queueIds.isEmpty()) {
			controllerHandler?.updatePlaybackState()
			return
		}

		isRestoring = true

		val index = restored.currentIndex.takeIf { it in restored.queueIds.indices } ?: 0
		// only keep the saved position if the current song survived the remap
		val positionMs = if (restored.currentIndex >= 0) {
			restored.positionMs.coerceAtLeast(0L)
		} else {
			0L
		}

		// resolve only what's needed to start, the rest is filled in by the controller
		val currentSong = restored.queueIds.getOrNull(index)?.let { id ->
			withContext(Dispatchers.IO) {
				songRepository.getQueueSongsByIds(listOf(id)).firstOrNull()
			}
		}
		currentSong?.let(::rememberCurrentSong)

		val mediaItems = withContext(Dispatchers.Default) {
			restored.queueIds.mapIndexed { itemIndex, id ->
				if (itemIndex == index && currentSong != null) currentSong.toMediaItem()
				else id.toBareMediaItem()
			}
		}

		_uiState.value = PlayerUiState(
			currentSong = currentSong?.toDomainSong(),
			currentIndex = index,
			isPaused = true,
			isShuffleEnabled = restored.isShuffleEnabled,
			shuffleOrder = restored.shuffleOrder,
			repeatMode = restored.repeatMode,
			progress = restored.progress,
			preservePitch = restored.preservePitch,
			playbackSpeed = restored.playbackSpeed,
			playbackBitrate = restored.playbackBitrate,
			playbackBitDepth = restored.playbackBitDepth,
			playbackSampleRate = restored.playbackSampleRate,
			playbackMimeType = restored.playbackMimeType,
			isTranscode = restored.isTranscode
		)

		controller.apply {
			// anchor the restored song at the head of the generated shuffle order
			setMediaItems(mediaItems, index, 0L)

			this.shuffleModeEnabled = restored.isShuffleEnabled
			this.repeatMode = restored.repeatMode
			this.playbackParameters = PlaybackParameters(restored.playbackSpeed)
		}

		controller.seekTo(index, positionMs)
		controller.prepare()
		checkAndAutoFillQueue()

		// the controller fills the queue in progressively, only then persist it again
		launch {
			uiState.first { state ->
				val count = controller.mediaItemCount
				count > 0 && state.queue.size == count
			}
			isRestoring = false
		}
	}

	private fun observeAndSaveState() = launch {
		uiState
			.distinctUntilChanged { old, new ->
				old.currentIndex == new.currentIndex &&
					old.queue == new.queue &&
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
		if (uiState.value.queue.isEmpty()) rememberCurrentSong(song)
		controller?.addMediaItem(song.toMediaItem())
		if (notify) snackBarManager.notifyAddedToQueue()
	}

	fun appendQueue(collection: DomainSongCollection, notify: Boolean = true) {
		appendQueueInternal(
			(if (collection is DomainAlbum) collection.songs.sortedWith(
				compareBy(
					{ it.discNumber },
					{ it.trackNumber }
				)
			) else collection.songs).map { it.toQueueSong() },
			notify
		)
	}

	fun appendQueue(songs: List<QueueSong>, notify: Boolean = true) {
		appendQueueInternal(songs, notify)
	}

	private fun appendQueueInternal(songs: List<QueueSong>, notify: Boolean) {
		val items = songs.map { it.toMediaItem() }
		rememberSongs(songs)
		if (uiState.value.queue.isEmpty()) songs.firstOrNull()?.let(::rememberCurrentSong)
		controller?.addMediaItems(items)
		if (notify) snackBarManager.notifyAddedToQueue()
	}

	fun removeFromQueue(index: Int) {
		val normalIndex = uiState.value.normalIndex(index)
		controller?.removeMediaItem(normalIndex)
	}

	fun moveQueueItem(fromIndex: Int, toIndex: Int) {
		val state = uiState.value
		if (fromIndex == toIndex ||
			fromIndex !in state.activeQueue.indices ||
			toIndex !in state.activeQueue.indices
		) return

		if (state.isShuffled) {
			controllerHandler?.moveOrder(fromIndex, toIndex)
		} else {
			controller?.moveMediaItem(fromIndex, toIndex)
		}
	}

	fun clearQueue() {
		val currentState = uiState.value
		val activeQueue = currentState.activeQueue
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
		} else {
			controller?.clearMediaItems()
			queueSongsById.clear()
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

		if (index in 0 until controller.mediaItemCount) {
			if (controller.currentMediaItemIndex == index && restart) {
				if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
					uiState.value.currentSong?.let { castSongToFCast(it) }
				} else {
					controller.seekTo(index, 0L)
					controller.play()
				}
			} else if (controller.currentMediaItemIndex != index) {
				controller.seekTo(index, 0L)
				if (fcastManager.connectionState.value !is FCastConnectionState.Connected) {
					controller.play()
				}
			}
		}
	}

	fun playNextSingle(song: QueueSong) = launch {
		val player = controller ?: return@launch
		val item = withContext(Dispatchers.Default) { song.toMediaItem() }

		val insertAt = player.nextInsertIndex()
		rememberSongs(listOf(song))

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

		controller?.let { player ->
			player.stop()
			player.clearMediaItems()
			player.setMediaItem(mediaItem)
			player.prepare()
			player.play()
		}
	}

	fun pause() = launch(Dispatchers.Main.immediate) {
		if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
			fcastManager.pause()
		}
		controller?.pause()
	}

	fun resume() = launch(Dispatchers.Main.immediate) {
		if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
			fcastManager.play()
		}
		val controller = controller ?: return@launch

		if (controller.playbackState == Player.STATE_ENDED) {
			controller.seekTo(0, 0L)
		}
		controller.play()
	}

	fun next() = launch(Dispatchers.Main.immediate) {
		val controller = controller ?: return@launch
		if (controller.hasNextMediaItem()) {
			controller.seekToNextMediaItem()
		} else if (controller.repeatMode == Player.REPEAT_MODE_ALL && controller.mediaItemCount > 0) {
			controller.seekTo(0, 0L)
		}
	}

	fun previous() = launch(Dispatchers.Main.immediate) {
		val controller = controller ?: return@launch
		if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
			val posSec = fcastManager.playbackState.value.positionSeconds
			if (posSec > 3.0) {
				fcastManager.seekTo(0.0)
			} else if (controller.hasPreviousMediaItem()) {
				controller.seekToPreviousMediaItem()
			} else {
				fcastManager.seekTo(0.0)
			}
		} else {
			if (controller.hasPreviousMediaItem() && controller.currentPosition <= 3000) {
				controller.seekToPreviousMediaItem()
			} else {
				controller.seekTo(0)
			}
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
		if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
			val durationSec = fcastManager.playbackState.value.durationSeconds
			if (durationSec > 0) {
				fcastManager.seekTo(normalized.toDouble() * durationSec)
			} else {
				val songDuration = uiState.value.currentSong?.duration?.inWholeSeconds ?: 0L
				if (songDuration > 0) {
					fcastManager.seekTo(normalized.toDouble() * songDuration)
				}
			}
			_uiState.update { it.copy(progress = normalized) }
		} else {
			controllerHandler?.seek(normalized)
		}
	}

	fun seek(positionMs: Long) = launch(Dispatchers.Main.immediate) {
		if (fcastManager.connectionState.value is FCastConnectionState.Connected) {
			fcastManager.seekTo(positionMs / 1000.0)
			val durationMs = uiState.value.currentSong?.duration?.inWholeMilliseconds ?: 0L
			if (durationMs > 0) {
				_uiState.update { it.copy(progress = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)) }
			}
		} else {
			controllerHandler?.seek(positionMs)
		}
	}

	fun setPlaybackSpeed(value: Float) = launch {
		controllerHandler?.setPlaybackSpeed(value)
	}

	fun setPreservePitch(value: Boolean) = launch {
		controllerHandler?.setPreservePitch(value)
	}
}
