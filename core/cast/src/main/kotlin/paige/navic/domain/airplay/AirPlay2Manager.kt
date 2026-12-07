/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import paige.navic.domain.cast.AIRPLAY_2_PROTOCOL
import paige.navic.domain.cast.CastConnectionState
import paige.navic.domain.cast.CastDevice
import paige.navic.domain.cast.CastManager
import paige.navic.domain.cast.CastPlaybackState
import paige.navic.domain.cast.CastRemoteAction
import paige.navic.domain.cast.CastStatus
import paige.navic.domain.raop.RaopAudioProcessor
import java.util.concurrent.CancellationException
import kotlin.time.Duration.Companion.milliseconds

@OptIn(UnstableApi::class)
class AirPlay2Manager(
	private val context: Context
) : CastManager {
	private val playerThread = HandlerThread("AirPlay2Player").apply { start() }
	private val playerHandler = Handler(playerThread.looper)
	private val playerDispatcher = Handler(playerThread.looper).asCoroutineDispatcher()
	private val scope = CoroutineScope(playerDispatcher + SupervisorJob())
	private val discovery = AirPlayDiscovery(context)
	private val identities = AirPlayIdentityStore(context)
	private val receiversById = mutableMapOf<String, AirPlayReceiver>()
	private val lock = Mutex()

	override val devices: StateFlow<List<CastDevice>>
		field = MutableStateFlow(emptyList())

	override val connectionState: StateFlow<CastConnectionState>
		field = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected)

	override val playbackState: StateFlow<CastPlaybackState>
		field = MutableStateFlow(CastPlaybackState())

	@Volatile
	private var receiver: AirPlayReceiver? = null

	@Volatile
	private var player: ExoPlayer? = null

	@Volatile
	private var session: AirPlay2Session? = null

	@Volatile
	private var target: AudioProcessor.AudioFormat? = null

	@Volatile
	private var paused = false

	@Volatile
	private var pendingPin: String? = null

	@Volatile
	private var remoteActionHandler: ((CastRemoteAction) -> Unit)? = null

	@Volatile
	private var volume = 0.5

	override val preferredLocalAddress: String?
		get() = null

	private var positionJob: Job? = null

	init {
		scope.launch {
			discovery.receivers.collect { found ->
				receiversById.clear()
				val visible = found.filter {
					it.audioSupport != AirPlayAudioSupport.NoAudio &&
						it.audioSupport != AirPlayAudioSupport.Unknown
				}
				visible.forEach { receiversById[castId(it)] = it }
				devices.value = visible.map {
					CastDevice(
						id = castId(it),
						name = it.name,
						protocol = AIRPLAY_2_PROTOCOL,
						secretIsPin = true,
						requiresPassword = it.audioSupport == AirPlayAudioSupport.NeedsPin &&
							identities.load(castId(it)) == null,
						unavailableReason = when (it.audioSupport) {
							AirPlayAudioSupport.AccessRestricted ->
								"Only available to the signed-in Apple account"

							AirPlayAudioSupport.NoTransientPairing ->
								"This receiver does not support AirPlay pairing"

							else -> null
						}
					)
				}
			}
		}
	}

	override fun startDiscovery() = discovery.start()
	override fun stopDiscovery() = discovery.stop()

	override fun hasSavedSecrets(): Boolean = identities.hasAny()

	override fun forgetSavedSecrets() = identities.clearAll()

	override fun connect(device: CastDevice, password: String?) {
		val found = receiversById[device.id] ?: return
		device.unavailableReason?.let { reason ->
			connectionState.value = CastConnectionState.Error(reason)
			return
		}
		Log.i(
			TAG,
			"connect ${device.name}, needsPin=${found.audioSupport == AirPlayAudioSupport.NeedsPin}"
		)
		connectionState.value = CastConnectionState.Connecting(device)
		scope.launch {
			lock.withLock {
				val pin = password?.takeIf { it.isNotBlank() }
				val needsPin = found.audioSupport == AirPlayAudioSupport.NeedsPin &&
					identities.load(found.id) == null
				val waiting = session?.takeIf { receiver?.id == found.id && it.isArmed }
				if (pin != null && waiting == null) {
					releasePlayer()
					receiver = found
					pendingPin = null
					if (needsPin) {
						armAndAsk(found)
						return@withLock
					}
				}
				if (waiting == null) {
					releasePlayer()
					receiver = found
					pendingPin = pin
					if (needsPin) {
						armAndAsk(found)
						return@withLock
					}
				} else {
					pendingPin = pin
				}
				try {
					ensurePlayer()
					startPositionUpdates()
					connectionState.value = CastConnectionState.Connected(device)
				} catch (error: Exception) {
					Log.w(TAG, "could not prepare airplay 2 playback", error)
					connectionState.value = CastConnectionState.Error(
						error.message ?: "AirPlay 2 is not reachable"
					)
					receiver = null
				}
			}
		}
	}

	private fun handleRemoteVolume(level: Double) {
		volume = level.coerceIn(0.0, 1.0)
		playbackState.value = playbackState.value.copy(volume = volume)
	}

	private fun handleRemoteCommand(command: AirPlayRemoteCommand) {
		Log.i(TAG, "remote command: $command")
		when (command) {
			AirPlayRemoteCommand.Play -> play()
			AirPlayRemoteCommand.Pause -> pause()
			AirPlayRemoteCommand.PlayPause -> if (paused) play() else pause()
			AirPlayRemoteCommand.Stop -> stop()
			AirPlayRemoteCommand.Next -> remoteActionHandler?.invoke(CastRemoteAction.Next)
			AirPlayRemoteCommand.Previous ->
				remoteActionHandler?.invoke(CastRemoteAction.Previous)
		}
	}

	override fun setRemoteActionHandler(handler: (CastRemoteAction) -> Unit) {
		remoteActionHandler = handler
	}

	private suspend fun armAndAsk(found: AirPlayReceiver) {
		val stream = AirPlay2Session(
			receiver = found,
			deviceId = DEVICE_ID,
			senderName = SENDER_NAME,
			sampleRate = SAMPLE_RATE,
			channels = CHANNELS,
			onRemoteCommand = ::handleRemoteCommand,
			onRemoteVolume = ::handleRemoteVolume,
			onRemoteSeek = ::seekTo,
			identityStore = identities,
			onEnded = { error -> if (error != null) Log.w(TAG, "the session ended", error) }
		)
		session = stream
		runCatching { withContext(Dispatchers.IO) { stream.arm() } }
			.onFailure { Log.w(TAG, "could not arm pairing", it) }
		connectionState.value = CastConnectionState.AwaitingSecret(found.id, found.name)
	}

	override fun disconnect() {
		connectionState.value = CastConnectionState.Disconnected
		scope.launch {
			lock.withLock {
				releasePlayer()
				receiver = null
				pendingPin = null
				playbackState.value = CastPlaybackState()
			}
		}
	}

	override suspend fun playUrl(
		url: String,
		contentType: String,
		title: String?,
		artist: String?,
		album: String?,
		coverUrl: String?,
		resumePositionSeconds: Double
	) {
		val exo = player ?: return
		val selected = receiver ?: return
		lock.withLock {
			try {
				paused = false
				playbackState.value =
					playbackState.value.copy(status = CastStatus.Buffering, trackUri = url)
				val stream = session ?: AirPlay2Session(
					receiver = selected,
					deviceId = DEVICE_ID,
					senderName = SENDER_NAME,
					sampleRate = SAMPLE_RATE,
					channels = CHANNELS,
					onRemoteCommand = ::handleRemoteCommand,
					onRemoteVolume = ::handleRemoteVolume,
					onRemoteSeek = ::seekTo,
					identityStore = identities,
					onEnded = { error -> if (error != null) Log.w(TAG, "the session ended", error) }
				).also { session = it }
				withContext(Dispatchers.IO) {
					if (stream.isRunning) {
						stream.updateItem(title, artist, album, 0.0, coverUrl)
					} else {
						stream.start(pendingPin, title, artist, album, coverUrl)
					}
				}
				withContext(playerDispatcher) {
					exo.setMediaItem(
						MediaItem.Builder().setUri(url).setMimeType(contentType).build(),
						(resumePositionSeconds.coerceAtLeast(0.0) * 1000).toLong()
					)
					exo.prepare()
					exo.playWhenReady = true
				}
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				Log.w(TAG, "airplay 2 stream did not start", error)
				closeSession()
				if (error is AirPlayPairingFailure && error.requiresPairingCode) {
					identities.clear(selected.id)
					pendingPin = null
					armAndAsk(selected)
					return@withLock
				}
				connectionState.value = CastConnectionState.Error(
					error.message ?: "AirPlay 2 stream did not start"
				)
				playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
			}
		}
	}

	override fun play() {
		paused = false
		onPlayer { player?.play() }
		val active = session
		if (active != null) scope.launch { withContext(Dispatchers.IO) { active.resume() } }
	}

	override fun pause() {
		paused = true
		onPlayer { player?.pause() }
		val active = session
		if (active != null) scope.launch { withContext(Dispatchers.IO) { active.pause() } }
		playbackState.value = playbackState.value.copy(status = CastStatus.Paused)
	}

	override fun stop() {
		onPlayer { player?.pause() }
		scope.launch { lock.withLock { closeSession() } }
		playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
	}

	override fun seekTo(positionSeconds: Double) {
		val position = (positionSeconds.coerceAtLeast(0.0) * 1000).toLong()
		onPlayer {
			player?.seekTo(position)
		}
		scope.launch { lock.withLock { session?.seek() } }
	}

	private fun onPlayer(block: () -> Unit) {
		if (Looper.myLooper() == playerThread.looper) block() else playerHandler.post(block)
	}

	override fun setVolume(volume: Double) {
		this.volume = volume.coerceIn(0.0, 1.0)
		playbackState.value = playbackState.value.copy(volume = this.volume)
		val active = session ?: return
		scope.launch { withContext(Dispatchers.IO) { active.setVolume(this@AirPlay2Manager.volume) } }
	}

	private fun ensurePlayer(): ExoPlayer {
		player?.let { return it }
		val format = AudioProcessor.AudioFormat(SAMPLE_RATE, CHANNELS, C.ENCODING_PCM_16BIT)
		target = format
		val processor = RaopAudioProcessor({ format }, object : RaopAudioProcessor.Listener {
			override fun onFormatChanged(format: AudioProcessor.AudioFormat) = Unit

			override fun onAudioData(
				format: AudioProcessor.AudioFormat,
				data: java.nio.ByteBuffer
			) {
				if (paused) return
				val bytes = ByteArray(data.remaining())
				data.get(bytes)
				session?.offer(bytes)
			}
		})
		val audioSink: AudioSink = DefaultAudioSink.Builder(context)
			.setEnableFloatOutput(false)
			.setAudioProcessors(arrayOf(processor))
			.build()
		val renderers =
			RenderersFactory { eventHandler, _, audioRendererEventListener, _, metadataRendererOutput ->
				arrayOf(
					FfmpegAudioRenderer(eventHandler, audioRendererEventListener, audioSink),
					MediaCodecAudioRenderer(
						context,
						MediaCodecSelector.DEFAULT,
						eventHandler,
						audioRendererEventListener,
						audioSink
					),
					MetadataRenderer(metadataRendererOutput, eventHandler.looper)
				)
			}

		return ExoPlayer.Builder(context, renderers)
			.setLooper(playerThread.looper)
			.build()
			.apply {
				volume = 0f
				setAudioAttributes(
					AudioAttributes.Builder()
						.setUsage(C.USAGE_MEDIA)
						.setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
						.build(),
					false
				)
				addListener(playerListener)
				player = this
			}
	}

	private val playerListener = object : Player.Listener {
		override fun onPlaybackStateChanged(state: Int) {
			if (state == Player.STATE_ENDED) {
				playbackState.value = playbackState.value.copy(
					status = CastStatus.Idle,
					completionCount = playbackState.value.completionCount + 1
				)
			} else {
				publishPlaybackState()
			}
		}

		override fun onIsPlayingChanged(isPlaying: Boolean) = publishPlaybackState()
		override fun onPositionDiscontinuity(
			oldPosition: Player.PositionInfo,
			newPosition: Player.PositionInfo,
			reason: Int
		) = publishPlaybackState()

		override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
			Log.w(TAG, "airplay 2 playback failed", error)
			connectionState.value =
				CastConnectionState.Error(error.message ?: "AirPlay 2 playback failed")
			playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
		}
	}

	private fun publishPlaybackState() {
		val exo = player ?: return
		val status = when (exo.playbackState) {
			Player.STATE_BUFFERING -> CastStatus.Buffering
			Player.STATE_READY -> if (exo.isPlaying) CastStatus.Playing else CastStatus.Paused
			else -> CastStatus.Idle
		}
		playbackState.value = playbackState.value.copy(
			status = status,
			positionSeconds = exo.currentPosition.coerceAtLeast(0L) / 1000.0,
			durationSeconds = exo.duration.takeIf { it >= 0L }?.div(1000.0) ?: 0.0,
			volume = volume
		)
		val stream = session
		if (stream != null) {
			val position = exo.currentPosition.coerceAtLeast(0L) / 1000.0
			val duration = exo.duration.takeIf { it >= 0L }?.div(1000.0) ?: 0.0
			scope.launch(Dispatchers.IO) {
				if (status == CastStatus.Playing && duration > 0) {
					stream.updateProgress(position, duration)
				} else {
					stream.updateMediaRemote(
						position,
						duration,
						status == CastStatus.Playing
					)
				}
			}
		}
	}

	private fun startPositionUpdates() {
		if (positionJob?.isActive == true) return
		positionJob = scope.launch {
			while (isActive) {
				publishPlaybackState()
				delay(POSITION_INTERVAL_MS.milliseconds)
			}
		}
	}

	private fun stopPositionUpdates() {
		positionJob?.cancel()
		positionJob = null
	}

	private suspend fun closeSession() {
		val current = session
		session = null
		if (current != null) withContext(Dispatchers.IO) { current.close() }
	}

	private suspend fun releasePlayer() {
		stopPositionUpdates()
		closeSession()
		val exo = player
		player = null
		if (exo != null) withContext(playerDispatcher) {
			exo.removeListener(playerListener)
			exo.release()
		}
		target = null
	}

	private fun castId(receiver: AirPlayReceiver) = receiver.id

	private companion object {
		const val TAG = "AirPlay2Manager"
		const val SAMPLE_RATE = 44_100
		const val CHANNELS = 2
		private const val POSITION_INTERVAL_MS = 500L
		const val DEVICE_ID = "AA:BB:CC:DD:EE:FF"
		const val SENDER_NAME = "Navic"
	}
}
