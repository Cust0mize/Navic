/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import paige.navic.domain.cast.CastConnectionState
import paige.navic.domain.cast.CastController
import paige.navic.domain.cast.CastPlayer
import java.util.concurrent.CopyOnWriteArraySet

@OptIn(UnstableApi::class)
class RoutingPlayer(
	val localPlayer: ExoPlayer,
	val castPlayer: CastPlayer,
	val castController: CastController
) : ForwardingPlayer(localPlayer) {

	private val scope = CoroutineScope(
		Handler(localPlayer.applicationLooper).asCoroutineDispatcher() + SupervisorJob()
	)
	private val listeners = CopyOnWriteArraySet<Player.Listener>()

	val isCasting: Boolean
		get() = castController.isCasting

	val activePlayer: Player
		get() = if (isCasting) castPlayer else localPlayer

	override fun getWrappedPlayer(): Player = activePlayer

	init {
		localPlayer.addListener(forwarderFor(localPlayer))
		castPlayer.addListener(forwarderFor(castPlayer))

		scope.launch {
			castController.connectionState.collectLatest { state ->
				when (state) {
					is CastConnectionState.Connected -> {
						val count = localPlayer.mediaItemCount
						// the cast player keeps its own mirror of these, so seed them first
						castPlayer.repeatMode = localPlayer.repeatMode
						castPlayer.shuffleModeEnabled = localPlayer.shuffleModeEnabled
						if (count > 0) {
							val items = (0 until count).map { localPlayer.getMediaItemAt(it) }
							val currentIndex = localPlayer.currentMediaItemIndex
							val pos = localPlayer.currentPosition
							castPlayer.setMediaItems(items, currentIndex, pos)
							castPlayer.prepare()
							if (localPlayer.playWhenReady) {
								castPlayer.play()
							}
						}
						localPlayer.pause()
						notifyStateChanged()
					}

					is CastConnectionState.Disconnected -> {
						castPlayer.stop()
						localPlayer.pause()
						notifyStateChanged()
					}
					is CastConnectionState.Error -> {
						val index = castPlayer.currentMediaItemIndex
						if (index in 0 until localPlayer.mediaItemCount) {
							localPlayer.seekTo(index, castPlayer.currentPosition)
						}
						val resume = castPlayer.playWhenReady
						castPlayer.stop()
						if (resume) localPlayer.play()
						notifyStateChanged()
					}
					else -> {}
				}
			}
		}
	}

	private fun forwarderFor(source: Player) = object : Player.Listener {
		private val isActive: Boolean
			get() = activePlayer === source

		override fun onEvents(player: Player, events: Player.Events) {
			if (isActive) listeners.forEach { it.onEvents(this@RoutingPlayer, events) }
		}

		override fun onTimelineChanged(timeline: Timeline, reason: Int) {
			if (isActive) listeners.forEach { it.onTimelineChanged(timeline, reason) }
		}

		override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
			if (isActive) listeners.forEach { it.onMediaItemTransition(mediaItem, reason) }
		}

		override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
			if (isActive) listeners.forEach { it.onMediaMetadataChanged(mediaMetadata) }
		}

		override fun onPlaybackStateChanged(playbackState: Int) {
			if (isActive) listeners.forEach { it.onPlaybackStateChanged(playbackState) }
		}

		override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
			if (isActive) listeners.forEach { it.onPlayWhenReadyChanged(playWhenReady, reason) }
		}

		override fun onIsPlayingChanged(isPlaying: Boolean) {
			if (isActive) listeners.forEach { it.onIsPlayingChanged(isPlaying) }
		}

		override fun onPositionDiscontinuity(
			oldPosition: Player.PositionInfo,
			newPosition: Player.PositionInfo,
			reason: Int
		) {
			if (isActive) listeners.forEach {
				it.onPositionDiscontinuity(
					oldPosition,
					newPosition,
					reason
				)
			}
		}

		override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
			if (isActive) listeners.forEach { it.onDeviceInfoChanged(deviceInfo) }
		}

		override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
			if (isActive) listeners.forEach { it.onDeviceVolumeChanged(volume, muted) }
		}

		override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
			if (isActive) listeners.forEach { it.onAvailableCommandsChanged(availableCommands) }
		}

		override fun onTracksChanged(tracks: Tracks) {
			if (isActive) listeners.forEach { it.onTracksChanged(tracks) }
		}

		override fun onIsLoadingChanged(isLoading: Boolean) {
			if (isActive) listeners.forEach { it.onIsLoadingChanged(isLoading) }
		}

		override fun onPlayerErrorChanged(error: PlaybackException?) {
			if (isActive) listeners.forEach { it.onPlayerErrorChanged(error) }
		}

		override fun onRepeatModeChanged(repeatMode: Int) {
			if (isActive) listeners.forEach { it.onRepeatModeChanged(repeatMode) }
		}

		override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
			if (isActive) listeners.forEach { it.onShuffleModeEnabledChanged(shuffleModeEnabled) }
		}

		override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
			if (isActive) listeners.forEach { it.onPlaybackParametersChanged(playbackParameters) }
		}

		override fun onVolumeChanged(volume: Float) {
			if (isActive) listeners.forEach { it.onVolumeChanged(volume) }
		}

		override fun onCues(cueGroup: CueGroup) {
			if (isActive) listeners.forEach { it.onCues(cueGroup) }
		}

		override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) {
			if (isActive) listeners.forEach { it.onPlaylistMetadataChanged(mediaMetadata) }
		}
	}

	private fun notifyStateChanged() {
		listeners.forEach { listener ->
			listener.onTimelineChanged(activePlayer.currentTimeline, TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
			listener.onMediaItemTransition(activePlayer.currentMediaItem, MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
			listener.onPlaybackStateChanged(activePlayer.playbackState)
			listener.onPlayWhenReadyChanged(activePlayer.playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
			listener.onIsPlayingChanged(activePlayer.isPlaying)
			listener.onDeviceInfoChanged(activePlayer.deviceInfo)
		}
	}

	override fun addListener(listener: Player.Listener) {
		listeners.add(listener)
	}

	override fun removeListener(listener: Player.Listener) {
		listeners.remove(listener)
	}

	override fun play() = activePlayer.play()
	override fun pause() = activePlayer.pause()
	override fun prepare() = activePlayer.prepare()
	override fun stop() = activePlayer.stop()
	override fun release() {
		scope.cancel()
		localPlayer.release()
		castPlayer.release()
	}

	override fun setPlayWhenReady(playWhenReady: Boolean) {
		activePlayer.playWhenReady = playWhenReady
	}

	override fun getPlayWhenReady(): Boolean = activePlayer.playWhenReady
	override fun getPlaybackState(): Int = activePlayer.playbackState
	override fun isPlaying(): Boolean = activePlayer.isPlaying

	override fun setMediaItems(mediaItems: List<MediaItem>) {
		localPlayer.setMediaItems(mediaItems)
		if (isCasting) castPlayer.setMediaItems(mediaItems)
	}

	override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
		localPlayer.setMediaItems(mediaItems, resetPosition)
		if (isCasting) castPlayer.setMediaItems(mediaItems, resetPosition)
	}

	override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
		localPlayer.setMediaItems(mediaItems, startIndex, startPositionMs)
		if (isCasting) castPlayer.setMediaItems(mediaItems, startIndex, startPositionMs)
	}

	override fun addMediaItems(mediaItems: List<MediaItem>) {
		localPlayer.addMediaItems(mediaItems)
		if (isCasting) castPlayer.addMediaItems(mediaItems)
	}

	override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
		localPlayer.addMediaItems(index, mediaItems)
		if (isCasting) castPlayer.addMediaItems(index, mediaItems)
	}

	override fun setMediaItem(mediaItem: MediaItem) {
		localPlayer.setMediaItem(mediaItem)
		if (isCasting) castPlayer.setMediaItem(mediaItem)
	}

	override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
		localPlayer.setMediaItem(mediaItem, resetPosition)
		if (isCasting) castPlayer.setMediaItem(mediaItem, resetPosition)
	}

	override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
		localPlayer.setMediaItem(mediaItem, startPositionMs)
		if (isCasting) castPlayer.setMediaItem(mediaItem, startPositionMs)
	}

	override fun addMediaItem(mediaItem: MediaItem) {
		localPlayer.addMediaItem(mediaItem)
		if (isCasting) castPlayer.addMediaItem(mediaItem)
	}

	override fun addMediaItem(index: Int, mediaItem: MediaItem) {
		localPlayer.addMediaItem(index, mediaItem)
		if (isCasting) castPlayer.addMediaItem(index, mediaItem)
	}

	override fun replaceMediaItem(index: Int, mediaItem: MediaItem) {
		localPlayer.replaceMediaItem(index, mediaItem)
		if (isCasting) castPlayer.replaceMediaItem(index, mediaItem)
	}

	override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: List<MediaItem>) {
		localPlayer.replaceMediaItems(fromIndex, toIndex, mediaItems)
		if (isCasting) castPlayer.replaceMediaItems(fromIndex, toIndex, mediaItems)
	}

	override fun moveMediaItem(currentIndex: Int, newIndex: Int) {
		localPlayer.moveMediaItem(currentIndex, newIndex)
		if (isCasting) castPlayer.moveMediaItem(currentIndex, newIndex)
	}

	override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {
		localPlayer.moveMediaItems(fromIndex, toIndex, newIndex)
		if (isCasting) castPlayer.moveMediaItems(fromIndex, toIndex, newIndex)
	}

	override fun removeMediaItem(index: Int) {
		localPlayer.removeMediaItem(index)
		if (isCasting) castPlayer.removeMediaItem(index)
	}

	override fun removeMediaItems(fromIndex: Int, toIndex: Int) {
		localPlayer.removeMediaItems(fromIndex, toIndex)
		if (isCasting) castPlayer.removeMediaItems(fromIndex, toIndex)
	}

	override fun clearMediaItems() {
		localPlayer.clearMediaItems()
		if (isCasting) castPlayer.clearMediaItems()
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
	override fun getMediaMetadata(): MediaMetadata = activePlayer.mediaMetadata
	override fun getDeviceInfo(): DeviceInfo = activePlayer.deviceInfo
	override fun getCurrentMediaItemIndex(): Int = activePlayer.currentMediaItemIndex
	override fun getCurrentPeriodIndex(): Int = activePlayer.currentPeriodIndex
	override fun getMediaItemCount(): Int = activePlayer.mediaItemCount
	override fun getCurrentTimeline(): Timeline = activePlayer.currentTimeline
	override fun getCurrentPosition(): Long = activePlayer.currentPosition
	override fun getContentPosition(): Long = activePlayer.contentPosition
	override fun getContentBufferedPosition(): Long = activePlayer.contentBufferedPosition
	override fun getDuration(): Long = activePlayer.duration
	override fun getBufferedPosition(): Long = activePlayer.bufferedPosition
	override fun getBufferedPercentage(): Int = activePlayer.bufferedPercentage
	override fun getTotalBufferedDuration(): Long = activePlayer.totalBufferedDuration
	override fun getCurrentLiveOffset(): Long = activePlayer.currentLiveOffset
	override fun isPlayingAd(): Boolean = activePlayer.isPlayingAd
	override fun getCurrentAdGroupIndex(): Int = activePlayer.currentAdGroupIndex
	override fun getCurrentAdIndexInAdGroup(): Int = activePlayer.currentAdIndexInAdGroup
	override fun isCurrentMediaItemDynamic(): Boolean = activePlayer.isCurrentMediaItemDynamic
	override fun isCurrentMediaItemLive(): Boolean = activePlayer.isCurrentMediaItemLive
	override fun isCurrentMediaItemSeekable(): Boolean = activePlayer.isCurrentMediaItemSeekable
	override fun getMaxSeekToPreviousPosition(): Long = activePlayer.maxSeekToPreviousPosition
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
			castController.setVolume(volume.toDouble())
		}
	}

	override fun getDeviceVolume(): Int = activePlayer.deviceVolume
	override fun isDeviceMuted(): Boolean = activePlayer.isDeviceMuted
	override fun setDeviceVolume(volume: Int) = activePlayer.setDeviceVolume(volume)
	override fun setDeviceVolume(volume: Int, flags: Int) =
		activePlayer.setDeviceVolume(volume, flags)

	override fun increaseDeviceVolume() = activePlayer.increaseDeviceVolume()
	override fun increaseDeviceVolume(flags: Int) = activePlayer.increaseDeviceVolume(flags)
	override fun decreaseDeviceVolume() = activePlayer.decreaseDeviceVolume()
	override fun decreaseDeviceVolume(flags: Int) = activePlayer.decreaseDeviceVolume(flags)
	override fun setDeviceMuted(muted: Boolean) = activePlayer.setDeviceMuted(muted)
	override fun setDeviceMuted(muted: Boolean, flags: Int) =
		activePlayer.setDeviceMuted(muted, flags)

	override fun getPlaybackParameters(): PlaybackParameters = activePlayer.playbackParameters
	override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
		activePlayer.playbackParameters = playbackParameters
	}
}
