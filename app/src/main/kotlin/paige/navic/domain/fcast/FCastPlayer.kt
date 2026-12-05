/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// some of the availableCommands items are deprecated
@file:Suppress("DEPRECATION")

package paige.navic.domain.fcast

import android.os.Handler
import android.os.Looper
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
import org.fcast.sender_sdk.PlaybackState
import kotlin.math.roundToInt

private const val MAX_VOLUME = 100

@OptIn(UnstableApi::class)
class FCastPlayer(
	looper: Looper,
	val fcastManager: FCastManager,
	private val localMediaServer: LocalMediaServer
) : SimpleBasePlayer(looper) {

	private val scope = CoroutineScope(Handler(looper).asCoroutineDispatcher() + SupervisorJob())

	private var playlist = mutableListOf<MediaItem>()
	private var currentItemIndex = 0
	private var playWhenReady = false
	private var currentPlaybackState = STATE_IDLE
	private var lastNonZeroVolume = MAX_VOLUME

	private val availableCommands = Player.Commands.Builder()
		.addAll(
			COMMAND_PLAY_PAUSE,
			COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
			COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
			COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
			COMMAND_SEEK_TO_MEDIA_ITEM,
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
			fcastManager.playbackState.collectLatest { fcastState ->
				val newState = when (fcastState.state) {
					PlaybackState.PLAYING -> STATE_READY
					PlaybackState.PAUSED -> STATE_READY
					PlaybackState.BUFFERING -> STATE_BUFFERING
					else -> STATE_IDLE
				}
				val isPlaying = fcastState.state == PlaybackState.PLAYING
				val isBuffering = fcastState.state == PlaybackState.BUFFERING
				playWhenReady = isPlaying || isBuffering
				currentPlaybackState = newState
				invalidateState()
			}
		}
	}

	override fun getState(): State {
		val fcastState = fcastManager.playbackState.value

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
		(fcastManager.playbackState.value.volume * MAX_VOLUME)
			.roundToInt()
			.coerceIn(0, MAX_VOLUME)

	private fun applyDeviceVolume(volume: Int) {
		val coerced = volume.coerceIn(0, MAX_VOLUME)
		if (coerced > 0) lastNonZeroVolume = coerced
		fcastManager.setVolume(coerced / MAX_VOLUME.toDouble())
	}

	private fun castCurrentItem(resumePositionMs: Long = 0L) {
		val item = playlist.getOrNull(currentItemIndex) ?: return
		val posMs = if (resumePositionMs == C.TIME_UNSET) 0L else resumePositionMs.coerceAtLeast(0L)
		scope.launch {
			val url = resolveStreamUrl(item)
			val coverUrl = resolveCoverUrl(item)
			if (url != null) {
				val title = item.mediaMetadata.title?.toString() ?: ""
				val mimeType = item.localConfiguration?.mimeType ?: "audio/mpeg"
				fcastManager.playUrl(
					url = url,
					contentType = mimeType,
					title = title,
					coverUrl = coverUrl,
					resumePositionSeconds = posMs / 1000.0
				)
			}
		}
	}

	private suspend fun resolveStreamUrl(item: MediaItem): String? {
		val songId = item.mediaId
		if (songId.startsWith("radio_")) {
			val radioUrl = item.localConfiguration?.uri?.toString() ?: return null
			return localMediaServer.getRadioUrl(radioUrl, fcastManager.preferredLocalAddress)
				?: radioUrl
		}
		return localMediaServer.getStreamUrl(songId, fcastManager.preferredLocalAddress)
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
		return localMediaServer.getCoverUrl(coverArtId, fcastManager.preferredLocalAddress)
			?: localMediaServer.getDirectCoverUrl(coverArtId)
	}

	override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
		this.playWhenReady = playWhenReady
		if (playWhenReady) {
			fcastManager.play()
		} else {
			fcastManager.pause()
		}
		return Futures.immediateVoidFuture()
	}

	override fun handleSeek(
		mediaItemIndex: Int,
		positionMs: Long,
		seekCommand: Int
	): ListenableFuture<*> {
		val targetPositionMs = if (positionMs == C.TIME_UNSET) 0L else positionMs.coerceAtLeast(0L)
		val targetIndex = if (playlist.isNotEmpty()) mediaItemIndex.coerceIn(0, playlist.size - 1) else 0

		if (targetIndex != currentItemIndex) {
			currentItemIndex = targetIndex
			castCurrentItem(targetPositionMs)
		} else {
			fcastManager.seekTo(targetPositionMs / 1000.0)
		}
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
		if (mediaItems.isNotEmpty()) {
			castCurrentItem(startPositionMs)
		} else {
			fcastManager.stop()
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
			fcastManager.setVolume(0.0)
		} else {
			applyDeviceVolume(lastNonZeroVolume)
		}
		return Futures.immediateVoidFuture()
	}

	override fun handleStop(): ListenableFuture<*> {
		fcastManager.stop()
		currentPlaybackState = STATE_IDLE
		return Futures.immediateVoidFuture()
	}

	override fun handleRelease(): ListenableFuture<*> {
		scope.cancel()
		fcastManager.stop()
		return Futures.immediateVoidFuture()
	}
}
