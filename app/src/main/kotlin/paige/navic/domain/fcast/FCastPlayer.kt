/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.fcast

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.fcast.sender_sdk.PlaybackState

@OptIn(UnstableApi::class)
class FCastPlayer(
	looper: Looper,
	val fcastManager: FCastManager,
	private val getStreamUrlForMediaItem: suspend (MediaItem) -> String?,
	private val getCoverUrlForMediaItem: suspend (MediaItem) -> String?
) : SimpleBasePlayer(looper) {

	private val scope = CoroutineScope(Handler(looper).asCoroutineDispatcher() + SupervisorJob())

	private var playlist = mutableListOf<MediaItem>()
	private var currentItemIndex = 0
	private var playWhenReady = false
	private var currentPlaybackState = STATE_IDLE

	private val availableCommands = Player.Commands.Builder()
		.addAll(
			COMMAND_PLAY_PAUSE,
			COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
			COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
			COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
			COMMAND_SEEK_TO_MEDIA_ITEM,
			COMMAND_GET_CURRENT_MEDIA_ITEM,
			COMMAND_GET_TIMELINE,
			COMMAND_CHANGE_MEDIA_ITEMS,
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

		val stateBuilder = State.Builder()
			.setAvailableCommands(availableCommands)
			.setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
			.setPlaybackState(currentPlaybackState)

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

	private fun castCurrentItem(resumePositionMs: Long = 0L) {
		val item = playlist.getOrNull(currentItemIndex) ?: return
		val posMs = if (resumePositionMs == C.TIME_UNSET) 0L else resumePositionMs.coerceAtLeast(0L)
		scope.launch {
			val url = getStreamUrlForMediaItem(item)
			val coverUrl = getCoverUrlForMediaItem(item)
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
		return Futures.immediateVoidFuture()
	}

	override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
		val from = fromIndex.coerceIn(0, playlist.size)
		val to = toIndex.coerceIn(from, playlist.size)
		for (i in (to - 1) downTo from) {
			playlist.removeAt(i)
		}
		if (currentItemIndex >= playlist.size) {
			currentItemIndex = (playlist.size - 1).coerceAtLeast(0)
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
