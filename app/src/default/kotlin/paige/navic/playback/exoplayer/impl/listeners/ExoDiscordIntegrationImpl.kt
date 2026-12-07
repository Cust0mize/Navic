/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.listeners

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.getSystemService
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import night.milkyway.antisocialcord.DiscordRpcClient
import night.milkyway.antisocialcord.api.AbstractRpcEventHandler
import night.milkyway.antisocialcord.model.Activity
import night.milkyway.antisocialcord.model.ActivityAssets
import night.milkyway.antisocialcord.model.ActivityTimestamps
import night.milkyway.antisocialcord.model.ActivityType
import night.milkyway.antisocialcord.model.RpcPayload
import night.milkyway.antisocialcord.model.StatusDisplayType
import org.koin.core.component.inject
import paige.navic.database.entity.QueueSong
import paige.navic.database.entity.toQueueSong
import paige.navic.discord.CoverArtUploadManager
import paige.navic.domain.model.DomainAlbum
import paige.navic.domain.model.settings.DiscordStatusType
import paige.navic.domain.repository.AlbumRepository
import paige.navic.domain.repository.SongRepository
import paige.navic.preferences.PreferenceManager

class ExoDiscordIntegrationImpl(val player: Player) : ExoDiscordIntegration {
	private val context: Context by inject()
	private val preferenceManager: PreferenceManager by inject()
	private val songRepository: SongRepository by inject()
	private val albumRepository: AlbumRepository by inject()
	private val coverArtUploadManager: CoverArtUploadManager by inject()

	private val powerManager =
		context.getSystemService<PowerManager>()!! // idk why this would ever be null but yk

	private val client = DiscordRpcClient(context)
	private val scope = CoroutineScope(Dispatchers.IO)
	private val playbackDispatcher = Handler(player.applicationLooper).asCoroutineDispatcher()
	private val mutex = Mutex()
	private val powerSaveChangedFlow = callbackFlow {
		val receiver = object : BroadcastReceiver() {
			override fun onReceive(p0: Context?, p1: Intent?) {
				launch {
					trySend(powerManager.isPowerSaveMode)
				}
			}
		}

		context.registerReceiver(
			receiver,
			IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
		)

		awaitClose { context.unregisterReceiver(receiver) }
	}.distinctUntilChanged()

	companion object {
		const val INVISIBLE_CHARACTER = '\u00A0'
		const val TAG = "ExoDiscordIntegration"
	}

	init {
		client.addListener(object : AbstractRpcEventHandler() {
			override fun onReady(payload: RpcPayload) {
				launch { setCurrentActivity(currentMediaItem()) }
			}
		})
		launch {
			merge(
				snapshotFlow { preferenceManager.enableDiscordIntegration },
				snapshotFlow { preferenceManager.disableRpcWhenPowerSaving },
				snapshotFlow { preferenceManager.discordStatusType },
				snapshotFlow { preferenceManager.discordAppId },
				powerSaveChangedFlow
			).collect {
				setCurrentActivity(currentMediaItem())
			}
		}
	}

	private fun launch(block: suspend CoroutineScope.() -> Unit) {
		scope.launch(block = block)
	}

	private suspend fun currentMediaItem(): MediaItem? =
		withContext(playbackDispatcher) { player.currentMediaItem }

	override fun onMediaItemTransition(
		mediaItem: MediaItem?,
		reason: @Player.MediaItemTransitionReason Int
	) {
		launch {
			setCurrentActivity(mediaItem)
		}
	}

	override fun onPlaybackStateChanged(playbackState: @Player.State Int) {
		launch {
			if (playbackState == Player.STATE_READY) {
				setCurrentActivity(currentMediaItem())
			}
		}
	}

	override fun onPositionDiscontinuity(
		oldPosition: Player.PositionInfo,
		newPosition: Player.PositionInfo,
		reason: @Player.DiscontinuityReason Int
	) {
		launch {
			val isSeekOrRepeat = reason == Player.DISCONTINUITY_REASON_SEEK ||
				reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION

			val jumpedToStart = newPosition.positionMs < 5000L
			val wasFurtherAlong = oldPosition.positionMs > 10000L

			if (isSeekOrRepeat && jumpedToStart && wasFurtherAlong) {
				val mediaItem = currentMediaItem()
				if (mediaItem != null) {
					setCurrentActivity(mediaItem)
				}
			}
		}
	}

	override fun onIsPlayingChanged(isPlaying: Boolean) {
		launch {
			if (!isPlaying) {
				setCurrentActivity(null)
			} else {
				setCurrentActivity(currentMediaItem())
			}
		}
	}

	override fun release() {
		scope.cancel()
		runCatching { client.disconnect() }
	}

	private fun isIntegrationEnabled() = preferenceManager.enableDiscordIntegration
		&& (!preferenceManager.disableRpcWhenPowerSaving
		|| !powerManager.isPowerSaveMode)

	private suspend fun setCurrentActivity(mediaItem: MediaItem?) = mutex.withLock {
		try {
			if (isIntegrationEnabled()) {
				if (!client.isConnectionReady && mediaItem != null) {
					client.connect(preferenceManager.discordAppId)
				}

				val isPlaying = withContext(playbackDispatcher) { player.isPlaying }
				if ((!isPlaying || mediaItem == null) && client.isConnectionReady) {
					client.clearActivity()
					return@withLock
				}

				val song = mediaItem?.let { songRepository.getSongById(it.mediaId) }
				val album = song?.albumId?.let { albumRepository.getAlbumById(it) }

				if (song != null) {
					val activity = createDiscordActivity(song = song.toQueueSong(), album = album)
					client.setActivity(activity) { result ->
						result.exceptionOrNull()
							?.let { Log.w(TAG, "discord did not take the activity", it) }
					}
					return@withLock
				}
			}
			client.clearActivity()

			if (client.isConnectionReady && !isIntegrationEnabled()) {
				client.setActivity(null) {
					client.disconnect()
				}
			}
		} catch (ex: Exception) {
			Log.e(TAG, "could not set current activity", ex)
		}
	}

	private suspend fun createDiscordActivity(song: QueueSong, album: DomainAlbum?): Activity {
		val nowMs = System.currentTimeMillis()
		val (currentPosMs, durationMs) = withContext(playbackDispatcher) {
			player.currentPosition.coerceAtLeast(0L) to player.duration
		}
		val startSec = (nowMs - currentPosMs)
		val endSec = if (durationMs > 0) {
			(startSec + durationMs)
		} else {
			null
		}

		val largeImage = (song.coverArtId ?: album?.coverArtId)
			?.let { coverArtUploadManager.getPublicUrl(it) }

		return Activity(
			name = "Navic",
			activityType = ActivityType.LISTENING,
			state = song.artistName?.padEnd(2, INVISIBLE_CHARACTER),
			details = song.title.padEnd(2, INVISIBLE_CHARACTER),
			statusDisplayType = preferenceManager.discordStatusType.wrappedType(),
			assets = ActivityAssets(
				largeUrl = null,
				largeImage = largeImage,
				largeText = song.albumTitle?.padEnd(2, INVISIBLE_CHARACTER),
				smallImage = null,
				smallText = null,
				smallUrl = null
			),
			timestamps = endSec?.let { ActivityTimestamps(startSec, endSec) }
		)
	}

	fun DiscordStatusType.wrappedType() = when (this) {
		DiscordStatusType.ArtistName -> StatusDisplayType.STATE
		DiscordStatusType.SongName -> StatusDisplayType.DETAILS
		DiscordStatusType.AppName -> StatusDisplayType.NAME
	}
}
