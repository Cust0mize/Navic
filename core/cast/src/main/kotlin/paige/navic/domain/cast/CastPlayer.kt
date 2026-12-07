/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// some of the availableCommands items are deprecated
@file:Suppress("DEPRECATION")

package paige.navic.domain.cast

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val MAX_VOLUME = 100

@OptIn(UnstableApi::class)
class CastPlayer(
	looper: Looper,
	val castController: CastController,
	private val localMediaServer: LocalMediaServer
) : SimpleBasePlayer(looper) {

	private val scope = CoroutineScope(Handler(looper).asCoroutineDispatcher() + SupervisorJob())

	private var playlist = mutableListOf<MediaItem>()
	private var currentItemIndex = 0
	private var playWhenReady = false
	private var currentPlaybackState = STATE_IDLE
	private var lastNonZeroVolume = MAX_VOLUME
	private var lastCompletionCount = 0
	private var repeatMode = REPEAT_MODE_OFF
	private var shuffleModeEnabled = false

	// baseplayer's timeline has no shuffle order support
	private var shuffleOrder: List<Int> = emptyList()

	// the item handed to the renderer for its own next button
	private var preloadedIndex: Int? = null
	private var preloadedUrl: String? = null

	private val availableCommands = Player.Commands.Builder()
		.addAll(
			COMMAND_PLAY_PAUSE,
			COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
			COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
			COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
			COMMAND_SEEK_TO_NEXT,
			COMMAND_SEEK_TO_PREVIOUS,
			COMMAND_SEEK_TO_MEDIA_ITEM,
			COMMAND_SET_REPEAT_MODE,
			COMMAND_SET_SHUFFLE_MODE,
			COMMAND_GET_CURRENT_MEDIA_ITEM,
			COMMAND_GET_METADATA,
			COMMAND_GET_TIMELINE,
			COMMAND_CHANGE_MEDIA_ITEMS,
			COMMAND_GET_DEVICE_VOLUME,
			COMMAND_SET_DEVICE_VOLUME,
			COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
			COMMAND_ADJUST_DEVICE_VOLUME,
			COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
			COMMAND_STOP
		)
		.build()

	init {
		scope.launch {
			castController.remoteActions.collectLatest { action ->
				when (action) {
					CastRemoteAction.Next -> seekToNext()
					CastRemoteAction.Previous -> seekToPrevious()
				}
			}
		}
		scope.launch {
			castController.playbackState.collectLatest { castState ->
				val newState = when (castState.status) {
					CastStatus.Playing, CastStatus.Paused -> STATE_READY
					CastStatus.Buffering -> STATE_BUFFERING
					CastStatus.Idle -> STATE_IDLE
				}
				playWhenReady = castState.status == CastStatus.Playing ||
					castState.status == CastStatus.Buffering
				currentPlaybackState = newState

				// the renderer follows the preloaded item on its own, so its
				// track has to be adopted before a completion is acted on
				val adopted = adoptRendererTrack(castState.trackUri)

				if (castState.completionCount > lastCompletionCount) {
					lastCompletionCount = castState.completionCount
					if (!adopted) advanceAfterCompletion()
				} else if (castState.completionCount < lastCompletionCount) {
					// a different device starts from zero, resync instead of advancing
					lastCompletionCount = castState.completionCount
				}
				invalidateState()
			}
		}
	}

	// the renderer can move to the preloaded item by itself (its remote next or
	// the end of the track); follow it instead of loading the same item again
	private fun adoptRendererTrack(trackUri: String?): Boolean {
		val index = preloadedIndex ?: return false
		if (index == currentItemIndex) return false
		if (!sameMediaUrl(trackUri, preloadedUrl)) return false
		Log.d("CastPlayer", "Renderer advanced itself to $index")
		currentItemIndex = index
		preloadedIndex = null
		preloadedUrl = null
		scope.launch { preloadNextItem() }
		return true
	}

	private fun advanceAfterCompletion() {
		val next = if (repeatMode == Player.REPEAT_MODE_ONE) {
			currentItemIndex
		} else {
			nextIndex()
		} ?: return
		Log.d("CastPlayer", "Advancing cast queue to $next")
		currentItemIndex = next
		playWhenReady = true
		currentPlaybackState = STATE_BUFFERING
		castCurrentItem()
	}

	private fun rebuildShuffleOrder() {
		shuffleOrder = playlist.indices.shuffled()
	}

	private fun shuffledNext(): Int? {
		if (shuffleOrder.size != playlist.size) rebuildShuffleOrder()
		val position = shuffleOrder.indexOf(currentItemIndex)
		return when {
			position < 0 -> null
			position + 1 <= shuffleOrder.lastIndex -> shuffleOrder[position + 1]
			repeatMode == REPEAT_MODE_ALL -> shuffleOrder.firstOrNull()
			else -> null
		}
	}

	private fun shuffledPrevious(): Int? {
		if (shuffleOrder.size != playlist.size) rebuildShuffleOrder()
		val position = shuffleOrder.indexOf(currentItemIndex)
		return when {
			position < 0 -> null
			position > 0 -> shuffleOrder[position - 1]
			repeatMode == REPEAT_MODE_ALL -> shuffleOrder.lastOrNull()
			else -> null
		}
	}

	private fun nextIndex(): Int? {
		if (playlist.isEmpty()) return null
		if (shuffleModeEnabled) return shuffledNext()
		if (currentItemIndex + 1 <= playlist.lastIndex) return currentItemIndex + 1
		return if (repeatMode == REPEAT_MODE_ALL) 0 else null
	}

	private fun previousIndex(): Int? {
		if (playlist.isEmpty()) return null
		if (shuffleModeEnabled) return shuffledPrevious()
		if (currentItemIndex > 0) return currentItemIndex - 1
		return if (repeatMode == REPEAT_MODE_ALL) playlist.lastIndex else null
	}

	override fun getState(): State {
		val fcastState = castController.playbackState.value

		val mediaItemDataList = playlist.mapIndexed { index, item ->
			val durationMs = item.mediaMetadata.durationMs
				?.takeIf { it > 0 }
				?: if (index == currentItemIndex && fcastState.durationSeconds > 0) {
					(fcastState.durationSeconds * 1000).toLong()
				} else {
					C.TIME_UNSET
				}
			MediaItemData.Builder("uid_${index}_${item.mediaId}")
				.setMediaItem(item)
				.setMediaMetadata(item.mediaMetadata)
				.setDurationUs(if (durationMs != C.TIME_UNSET && durationMs > 0) durationMs * 1000 else C.TIME_UNSET)
				.setIsSeekable(true)
				.build()
		}

		val positionMs = (fcastState.positionSeconds * 1000).toLong()
		val deviceVolume = currentDeviceVolume()

		val stateBuilder = State.Builder()
			.setAvailableCommands(availableCommands)
			.setRepeatMode(repeatMode)
			.setShuffleModeEnabled(shuffleModeEnabled)
			.setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
			.setPlaybackState(currentPlaybackState)
			.setDeviceInfo(
				DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
					.setMinVolume(0)
					.setMaxVolume(MAX_VOLUME)
					.build()
			)
			.setDeviceVolume(deviceVolume)
			.setIsDeviceMuted(deviceVolume == 0)

		if (mediaItemDataList.isNotEmpty()) {
			val validIndex = currentItemIndex.coerceIn(0, mediaItemDataList.size - 1)
			stateBuilder.setPlaylist(mediaItemDataList)
			stateBuilder.setCurrentMediaItemIndex(validIndex)
		} else {
			stateBuilder.setCurrentMediaItemIndex(C.INDEX_UNSET)
		}

		stateBuilder.setContentPositionMs(positionMs.coerceAtLeast(0L))

		return stateBuilder.build()
	}

	private fun currentDeviceVolume(): Int =
		(castController.playbackState.value.volume * MAX_VOLUME)
			.roundToInt()
			.coerceIn(0, MAX_VOLUME)

	private fun applyDeviceVolume(volume: Int) {
		val coerced = volume.coerceIn(0, MAX_VOLUME)
		if (coerced > 0) lastNonZeroVolume = coerced
		castController.setVolume(coerced / MAX_VOLUME.toDouble())
	}

	private fun castCurrentItem(resumePositionMs: Long = 0L) {
		val item = playlist.getOrNull(currentItemIndex) ?: return
		val posMs = if (resumePositionMs == C.TIME_UNSET) 0L else resumePositionMs.coerceAtLeast(0L)
		if (item.castTitle.isEmpty()) Log.w("CastPlayer", "No metadata for ${item.mediaId}")
		// anything preloaded belonged to the item being replaced
		preloadedIndex = null
		preloadedUrl = null
		scope.launch {
			val url = resolveStreamUrl(item) ?: return@launch
			castController.playUrl(
				url = url,
				contentType = resolveContentType(item),
				title = item.castTitle,
				artist = item.castArtist,
				album = item.castAlbum,
				coverUrl = resolveCoverUrl(item),
				resumePositionSeconds = posMs / 1000.0
			)
			preloadNextItem()
		}
	}

	// handing the next item over keeps the renderer's own next button alive and
	// lets it change tracks without a stop/set round trip
	private suspend fun preloadNextItem() {
		val index = if (repeatMode == REPEAT_MODE_ONE) currentItemIndex else nextIndex()
		val item = index?.let { playlist.getOrNull(it) }
		val url = item?.let { resolveStreamUrl(it) }
		if (index == null || item == null || url == null) {
			preloadedIndex = null
			preloadedUrl = null
			castController.setNextUrl(null, null, null, null, null, null)
			return
		}
		preloadedIndex = index
		preloadedUrl = url
		castController.setNextUrl(
			url = url,
			contentType = resolveContentType(item),
			title = item.castTitle,
			artist = item.castArtist,
			album = item.castAlbum,
			coverUrl = resolveCoverUrl(item)
		)
		// a repeated track is already in the renderer's hands
		if (index != currentItemIndex) localMediaServer.prefetch(item.mediaId)
	}

	private val MediaItem.castTitle: String
		get() = mediaMetadata.title?.toString().orEmpty()

	private val MediaItem.castArtist: String?
		get() = mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }

	private val MediaItem.castAlbum: String?
		get() = mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }

	private suspend fun resolveContentType(item: MediaItem): String {
		if (!item.mediaId.startsWith("radio_")) {
			localMediaServer.getStreamContentType(item.mediaId)?.let { return it }
		}
		return item.localConfiguration?.mimeType ?: "audio/mpeg"
	}

	private suspend fun resolveStreamUrl(item: MediaItem): String? {
		val songId = item.mediaId
		if (songId.startsWith("radio_")) {
			val radioUrl = item.localConfiguration?.uri?.toString() ?: return null
			return localMediaServer.getRadioUrl(radioUrl, castController.preferredLocalAddress)
				?: radioUrl
		}
		return localMediaServer.getStreamUrl(songId, castController.preferredLocalAddress)
			?: localMediaServer.getDirectStreamUrl(songId)
	}

	private fun resolveCoverUrl(item: MediaItem): String? {
		val artworkUri = item.mediaMetadata.artworkUri ?: return null
		val coverArtId = when (artworkUri.scheme) {
			"content" if artworkUri.authority?.contains("cover-art") == true ->
				artworkUri.lastPathSegment

			"navic" if artworkUri.host == "cover" ->
				artworkUri.lastPathSegment

			else -> artworkUri.lastPathSegment
		}
		if (coverArtId.isNullOrEmpty()) return null
		return localMediaServer.getCoverUrl(coverArtId, castController.preferredLocalAddress)
			?: localMediaServer.getDirectCoverUrl(coverArtId)
	}

	override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
		this.playWhenReady = playWhenReady
		if (playWhenReady) {
			castController.play()
		} else {
			castController.pause()
		}
		return Futures.immediateVoidFuture()
	}

	override fun handleSeek(
		mediaItemIndex: Int,
		positionMs: Long,
		seekCommand: Int
	): ListenableFuture<*> {
		if (playlist.isEmpty()) return Futures.immediateVoidFuture()
		val targetPositionMs = if (positionMs == C.TIME_UNSET) 0L else positionMs.coerceAtLeast(0L)
		// baseplayer resolves next/previous against an unshuffled timeline, so the
		// real target has to come from here to honour shuffle and repeat
		val targetIndex = when (seekCommand) {
			COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> nextIndex()
			// position 0 means baseplayer picked "restart this item" over going back
			COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
				if (positionMs == 0L) currentItemIndex else previousIndex()

			else -> mediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: currentItemIndex
		} ?: return Futures.immediateVoidFuture()

		if (targetIndex != currentItemIndex) {
			currentItemIndex = targetIndex
			castCurrentItem(targetPositionMs)
		} else {
			castController.seekTo(targetPositionMs / 1000.0)
		}
		return Futures.immediateVoidFuture()
	}

	override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
		this.repeatMode = repeatMode
		scope.launch { preloadNextItem() }
		return Futures.immediateVoidFuture()
	}

	override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
		this.shuffleModeEnabled = shuffleModeEnabled
		if (shuffleModeEnabled) rebuildShuffleOrder()
		scope.launch { preloadNextItem() }
		return Futures.immediateVoidFuture()
	}

	override fun handleSetMediaItems(
		mediaItems: List<MediaItem>,
		startIndex: Int,
		startPositionMs: Long
	): ListenableFuture<*> {
		playlist.clear()
		playlist.addAll(mediaItems)
		currentItemIndex = if (mediaItems.isNotEmpty()) startIndex.coerceIn(0, mediaItems.size - 1) else 0
		if (shuffleModeEnabled) rebuildShuffleOrder()
		if (mediaItems.isNotEmpty()) {
			castCurrentItem(startPositionMs)
		} else {
			castController.stop()
			scope.launch { preloadNextItem() }
		}
		return Futures.immediateVoidFuture()
	}

	override fun handleAddMediaItems(
		index: Int,
		mediaItems: List<MediaItem>
	): ListenableFuture<*> {
		val insertIndex = index.coerceIn(0, playlist.size)
		playlist.addAll(insertIndex, mediaItems)
		// items inserted before the current one shift it right, otherwise the
		// cast player would report a different item than the local player
		if (insertIndex <= currentItemIndex) currentItemIndex += mediaItems.size
		if (shuffleModeEnabled) rebuildShuffleOrder()
		scope.launch { preloadNextItem() }
		return Futures.immediateVoidFuture()
	}

	override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
		val from = fromIndex.coerceIn(0, playlist.size)
		val to = toIndex.coerceIn(from, playlist.size)
		if (from == to) return Futures.immediateVoidFuture()

		val removed = to - from
		playlist.subList(from, to).clear()
		currentItemIndex = when {
			currentItemIndex >= to -> currentItemIndex - removed
			currentItemIndex >= from -> from
			else -> currentItemIndex
		}.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
		if (shuffleModeEnabled) rebuildShuffleOrder()
		scope.launch { preloadNextItem() }
		return Futures.immediateVoidFuture()
	}

	override fun handleMoveMediaItems(
		fromIndex: Int,
		toIndex: Int,
		newIndex: Int
	): ListenableFuture<*> {
		val from = fromIndex.coerceIn(0, playlist.size)
		val to = toIndex.coerceIn(from, playlist.size)
		if (from == to) return Futures.immediateVoidFuture()

		val count = to - from
		val newFrom = newIndex.coerceIn(0, playlist.size - count)
		val current = currentItemIndex
		Util.moveItems(playlist, from, to, newFrom)
		currentItemIndex = when {
			current in from until to -> newFrom + (current - from)
			current >= to -> {
				val afterRemoval = current - count
				if (afterRemoval >= newFrom) afterRemoval + count else afterRemoval
			}

			current >= newFrom -> current + count
			else -> current
		}.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
		if (shuffleModeEnabled) rebuildShuffleOrder()
		scope.launch { preloadNextItem() }
		return Futures.immediateVoidFuture()
	}

	override fun handleSetDeviceVolume(
		deviceVolume: Int,
		flags: Int
	): ListenableFuture<*> {
		applyDeviceVolume(deviceVolume)
		return Futures.immediateVoidFuture()
	}

	override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> {
		applyDeviceVolume(currentDeviceVolume() + 1)
		return Futures.immediateVoidFuture()
	}

	override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> {
		applyDeviceVolume(currentDeviceVolume() - 1)
		return Futures.immediateVoidFuture()
	}

	override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> {
		if (muted) {
			val current = currentDeviceVolume()
			if (current > 0) lastNonZeroVolume = current
			castController.setVolume(0.0)
		} else {
			applyDeviceVolume(lastNonZeroVolume)
		}
		return Futures.immediateVoidFuture()
	}

	override fun handleStop(): ListenableFuture<*> {
		castController.stop()
		currentPlaybackState = STATE_IDLE
		return Futures.immediateVoidFuture()
	}

	override fun handleRelease(): ListenableFuture<*> {
		scope.cancel()
		castController.stop()
		return Futures.immediateVoidFuture()
	}
}
