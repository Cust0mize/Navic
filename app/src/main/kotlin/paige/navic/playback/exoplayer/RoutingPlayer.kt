/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import android.os.Handler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import paige.navic.domain.fcast.FCastConnectionState
import paige.navic.domain.fcast.FCastManager
import paige.navic.domain.fcast.FCastPlayer
import java.util.concurrent.CopyOnWriteArraySet

@OptIn(UnstableApi::class)
class RoutingPlayer(
	val localPlayer: ExoPlayer,
	val fcastPlayer: FCastPlayer,
	val fcastManager: FCastManager
) : ForwardingPlayer(localPlayer) {

	private val scope = CoroutineScope(
		Handler(localPlayer.applicationLooper).asCoroutineDispatcher() + SupervisorJob()
	)
	private val listeners = CopyOnWriteArraySet<Player.Listener>()

	val isCasting: Boolean
		get() = fcastManager.connectionState.value is FCastConnectionState.Connected

	val activePlayer: Player
		get() = if (isCasting) fcastPlayer else localPlayer

	override fun getWrappedPlayer(): Player = activePlayer

	init {
		val forwarder = object : Player.Listener {
			override fun onEvents(player: Player, events: Player.Events) {
				if (isCasting) {
					listeners.forEach { it.onEvents(this@RoutingPlayer, events) }
				}
			}

			override fun onTimelineChanged(timeline: Timeline, reason: Int) {
				if (isCasting) {
					listeners.forEach { it.onTimelineChanged(timeline, reason) }
				}
			}

			override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
				if (isCasting) {
					listeners.forEach { it.onMediaItemTransition(mediaItem, reason) }
				}
			}

			override fun onPlaybackStateChanged(playbackState: Int) {
				if (isCasting) {
					listeners.forEach { it.onPlaybackStateChanged(playbackState) }
				}
			}

			override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
				if (isCasting) {
					listeners.forEach { it.onPlayWhenReadyChanged(playWhenReady, reason) }
				}
			}

			override fun onIsPlayingChanged(isPlaying: Boolean) {
				if (isCasting) {
					listeners.forEach { it.onIsPlayingChanged(isPlaying) }
				}
			}

			override fun onPositionDiscontinuity(
				oldPosition: Player.PositionInfo,
				newPosition: Player.PositionInfo,
				reason: Int
			) {
				if (isCasting) {
					listeners.forEach { it.onPositionDiscontinuity(oldPosition, newPosition, reason) }
				}
			}
		}

		fcastPlayer.addListener(forwarder)

		scope.launch {
			fcastManager.connectionState.collectLatest { state ->
				when (state) {
					is FCastConnectionState.Connected -> {
						val count = localPlayer.mediaItemCount
						if (count > 0) {
							val items = (0 until count).map { localPlayer.getMediaItemAt(it) }
							val currentIndex = localPlayer.currentMediaItemIndex
							val pos = localPlayer.currentPosition
							fcastPlayer.setMediaItems(items, currentIndex, pos)
							fcastPlayer.prepare()
							if (localPlayer.playWhenReady) {
								fcastPlayer.play()
							}
						}
						localPlayer.pause()
						notifyStateChanged()
					}
					is FCastConnectionState.Disconnected -> {
						fcastPlayer.stop()
						localPlayer.pause()
						notifyStateChanged()
					}
					else -> {}
				}
			}
		}
	}

	private fun notifyStateChanged() {
		listeners.forEach { listener ->
			listener.onTimelineChanged(activePlayer.currentTimeline, TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
			listener.onMediaItemTransition(activePlayer.currentMediaItem, MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
			listener.onPlaybackStateChanged(activePlayer.playbackState)
			listener.onPlayWhenReadyChanged(activePlayer.playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
			listener.onIsPlayingChanged(activePlayer.isPlaying)
		}
	}

	override fun addListener(listener: Player.Listener) {
		listeners.add(listener)
		super.addListener(listener)
	}

	override fun removeListener(listener: Player.Listener) {
		listeners.remove(listener)
		super.removeListener(listener)
	}

	override fun play() = activePlayer.play()
	override fun pause() = activePlayer.pause()
	override fun prepare() = activePlayer.prepare()
	override fun stop() = activePlayer.stop()
	override fun release() {
		scope.cancel()
		localPlayer.release()
		fcastPlayer.release()
	}

	override fun setPlayWhenReady(playWhenReady: Boolean) {
		activePlayer.playWhenReady = playWhenReady
	}

	override fun getPlayWhenReady(): Boolean = activePlayer.playWhenReady
	override fun getPlaybackState(): Int = activePlayer.playbackState
	override fun isPlaying(): Boolean = activePlayer.isPlaying

	override fun setMediaItems(mediaItems: List<MediaItem>) {
		localPlayer.setMediaItems(mediaItems)
		if (isCasting) fcastPlayer.setMediaItems(mediaItems)
	}

	override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
		localPlayer.setMediaItems(mediaItems, resetPosition)
		if (isCasting) fcastPlayer.setMediaItems(mediaItems, resetPosition)
	}

	override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
		localPlayer.setMediaItems(mediaItems, startIndex, startPositionMs)
		if (isCasting) fcastPlayer.setMediaItems(mediaItems, startIndex, startPositionMs)
	}

	override fun addMediaItems(mediaItems: List<MediaItem>) {
		localPlayer.addMediaItems(mediaItems)
		if (isCasting) fcastPlayer.addMediaItems(mediaItems)
	}

	override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
		localPlayer.addMediaItems(index, mediaItems)
		if (isCasting) fcastPlayer.addMediaItems(index, mediaItems)
	}

	override fun removeMediaItem(index: Int) {
		localPlayer.removeMediaItem(index)
		if (isCasting) fcastPlayer.removeMediaItem(index)
	}

	override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
		localPlayer.removeMediaItems(fromIndex, toIndex)
		if (isCasting) fcastPlayer.removeMediaItems(fromIndex, toIndex)
	}

	override fun clearMediaItems() {
		localPlayer.clearMediaItems()
		if (isCasting) fcastPlayer.clearMediaItems()
	}

	override fun seekTo(positionMs: Long) {
		if (isCasting) localPlayer.seekTo(positionMs)
		activePlayer.seekTo(positionMs)
	}

	override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
		if (isCasting) localPlayer.seekTo(mediaItemIndex, positionMs)
		activePlayer.seekTo(mediaItemIndex, positionMs)
	}

	override fun seekToNext() {
		if (isCasting) localPlayer.seekToNext()
		activePlayer.seekToNext()
	}

	override fun seekToPrevious() {
		if (isCasting) localPlayer.seekToPrevious()
		activePlayer.seekToPrevious()
	}

	override fun seekToNextMediaItem() {
		if (isCasting) localPlayer.seekToNextMediaItem()
		activePlayer.seekToNextMediaItem()
	}

	override fun seekToPreviousMediaItem() {
		if (isCasting) localPlayer.seekToPreviousMediaItem()
		activePlayer.seekToPreviousMediaItem()
	}

	override fun getCurrentMediaItem(): MediaItem? = activePlayer.currentMediaItem
	override fun getCurrentMediaItemIndex(): Int = activePlayer.currentMediaItemIndex
	override fun getMediaItemCount(): Int = activePlayer.mediaItemCount
	override fun getCurrentTimeline(): Timeline = activePlayer.currentTimeline
	override fun getCurrentPosition(): Long = activePlayer.currentPosition
	override fun getDuration(): Long = activePlayer.duration
	override fun getBufferedPosition(): Long = activePlayer.bufferedPosition
	override fun getAvailableCommands(): Player.Commands = activePlayer.availableCommands
	override fun isCommandAvailable(command: Int): Boolean = activePlayer.isCommandAvailable(command)

	override fun getRepeatMode(): Int = activePlayer.repeatMode
	override fun setRepeatMode(repeatMode: Int) {
		activePlayer.repeatMode = repeatMode
		if (isCasting) {
			localPlayer.repeatMode = repeatMode
		}
	}

	override fun getShuffleModeEnabled(): Boolean = activePlayer.shuffleModeEnabled
	override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
		activePlayer.shuffleModeEnabled = shuffleModeEnabled
		if (isCasting) {
			localPlayer.shuffleModeEnabled = shuffleModeEnabled
		}
	}

	override fun getVolume(): Float = activePlayer.volume
	override fun setVolume(volume: Float) {
		activePlayer.volume = volume
		if (isCasting) {
			fcastManager.setVolume(volume.toDouble())
		}
	}

	override fun getPlaybackParameters(): PlaybackParameters = activePlayer.playbackParameters
	override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
		activePlayer.playbackParameters = playbackParameters
	}
}
