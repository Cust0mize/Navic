/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import paige.navic.domain.cast.AIRPLAY_PROTOCOL
import paige.navic.domain.cast.CastConnectionState
import paige.navic.domain.cast.CastDevice
import paige.navic.domain.cast.CastManager
import paige.navic.domain.cast.CastPlaybackState
import paige.navic.domain.cast.CastStatus
import java.util.concurrent.CancellationException

@OptIn(UnstableApi::class)
class RaopManager(
	private val context: Context
) : CastManager {
	private val playerThread = HandlerThread("RaopPlayer").apply { start() }
	private val playerHandler = Handler(playerThread.looper)
	private val playerDispatcher = Handler(playerThread.looper).asCoroutineDispatcher()
	private val scope = CoroutineScope(playerDispatcher + SupervisorJob())
	private val discovery = RaopDiscovery(context)
	private val credentialStore = RaopCredentialStore(context)
	private val receiversById = mutableMapOf<String, RaopReceiver>()
	private val streamMutex = kotlinx.coroutines.sync.Mutex()
	private var connectionGeneration = 0

	override val devices: StateFlow<List<CastDevice>>
		field = MutableStateFlow(emptyList())

	override val connectionState: StateFlow<CastConnectionState>
		field = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected)

	override val playbackState: StateFlow<CastPlaybackState>
		field = MutableStateFlow(CastPlaybackState())

	@Volatile
	private var receiver: RaopReceiver? = null

	@Volatile
	private var player: ExoPlayer? = null

	@Volatile
	private var stream: RaopStreamSession? = null

	@Volatile
	private var streamFormat: AudioProcessor.AudioFormat? = null

	@Volatile
	private var pendingAudioFormat: CompletableDeferred<AudioProcessor.AudioFormat>? = null

	@Volatile
	private var currentUrl: String? = null

	@Volatile
	private var currentTitle: String? = null

	@Volatile
	private var currentArtist: String? = null

	@Volatile
	private var currentAlbum: String? = null

	@Volatile
	private var currentPassword: String? = null

	@Volatile
	private var currentVolume: Double = 0.33

	override val preferredLocalAddress: String?
		get() = null

	init {
		scope.launch {
			discovery.receivers.collect { found ->
				receiversById.clear()
				found.forEach { receiversById[it.id] = it }
				devices.value = found.map {
					CastDevice(it.id, it.name, AIRPLAY_PROTOCOL, it.requiresPassword)
				}
			}
		}
	}

	private fun onPlayer(block: () -> Unit) {
		if (Looper.myLooper() == playerThread.looper) block() else playerHandler.post(block)
	}

	override fun startDiscovery() = discovery.start()
	override fun stopDiscovery() = discovery.stop()

	override fun connect(device: CastDevice, password: String?) {
		val found = receiversById[device.id] ?: return
		val generation = ++connectionGeneration
		val suppliedPassword = password ?: runCatching { credentialStore.get(found.id) }.getOrNull()
		currentVolume = 0.33
		playbackState.value = CastPlaybackState(volume = currentVolume)
		connectionState.value = CastConnectionState.Connecting(device)
		scope.launch {
			streamMutex.withLock {
				if (generation != connectionGeneration) return@withLock
				resetPlayback()
				if (generation != connectionGeneration) return@withLock
				receiver = found
				currentPassword = suppliedPassword
				if (found.requiresPassword && currentPassword == null) {
					connectionState.value =
						CastConnectionState.Error("Receiver requires a password")
					return@withLock
				}
				try {
					ensurePlayer()
					connectionState.value = CastConnectionState.Connected(device)
				} catch (error: Exception) {
					Log.e(TAG, "Could not initialize RAOP playback", error)
					connectionState.value =
						CastConnectionState.Error("Could not initialize RAOP playback")
				}
			}
		}
	}

	override fun hasSavedSecrets(): Boolean =
		runCatching { credentialStore.hasAny() }.getOrDefault(false)

	override fun forgetSavedSecrets() {
		runCatching { credentialStore.clearAll() }
		currentPassword = null
	}

	override fun disconnect() {
		connectionGeneration++
		connectionState.value = CastConnectionState.Disconnected
		scope.launch {
			streamMutex.withLock {
				resetPlayback()
				receiver = null
				currentPassword = null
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
		val selected = receiver ?: return
		val exo = player ?: return
		streamMutex.lock()
		try {
			closeStream()
			currentUrl = url
			currentTitle = title
			currentArtist = artist
			currentAlbum = album
			playbackState.value =
				playbackState.value.copy(status = CastStatus.Buffering, trackUri = url)

			val nextStream = newStream(selected, title, artist, album)
			stream = nextStream
			val formatWaiter = if (streamFormat == null) {
				CompletableDeferred<AudioProcessor.AudioFormat>().also { pendingAudioFormat = it }
			} else {
				null
			}
			onPlayer {
				exo.setMediaItem(
					MediaItem.Builder()
						.setUri(url)
						.setMimeType(contentType)
						.build(),
					(resumePositionSeconds.coerceAtLeast(0.0) * 1000).toLong()
				)
				exo.prepare()
			}
			val format = streamFormat ?: withTimeout(FORMAT_TIMEOUT_MS) { formatWaiter!!.await() }
			withContext(Dispatchers.IO) { nextStream.start(format, currentVolume) }
			onPlayer {
				exo.playWhenReady = true
			}
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			applyPlaybackError(selected, error)
		} finally {
			pendingAudioFormat = null
			streamMutex.unlock()
		}
	}

	override fun play() {
		scope.launch {
			streamMutex.withLock {
				val exo = player ?: return@withLock
				if (stream != null) {
					exo.play()
					return@withLock
				}
				val format = streamFormat ?: return@withLock
				val selected = receiver ?: return@withLock
				if (currentUrl == null) return@withLock
				if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
				try {
					val nextStream = newStream(selected, currentTitle, currentArtist, currentAlbum)
					stream = nextStream
					withContext(Dispatchers.IO) { nextStream.start(format, currentVolume) }
					exo.play()
				} catch (error: CancellationException) {
					throw error
				} catch (error: Exception) {
					applyPlaybackError(selected, error)
				}
			}
		}
	}

	override fun pause() {
		scope.launch {
			streamMutex.withLock {
				onPlayer { player?.pause() }
				closeStream()
				updatePlaybackState(CastStatus.Paused)
			}
		}
	}

	override fun stop() {
		scope.launch {
			streamMutex.withLock {
				onPlayer { player?.pause() }
				onPlayer { player?.seekTo(0) }
				closeStream()
				updatePlaybackState(CastStatus.Idle)
			}
		}
	}

	override fun seekTo(positionSeconds: Double) {
		scope.launch {
			streamMutex.withLock {
				val exo = player ?: return@withLock
				val resume = exo.playWhenReady
				exo.pause()
				exo.seekTo((positionSeconds.coerceAtLeast(0.0) * 1000).toLong())
				val selected = receiver ?: return@withLock
				val format = streamFormat ?: return@withLock
				try {
					closeStream()
					val nextStream = newStream(selected, currentTitle, currentArtist, currentAlbum)
					stream = nextStream
					withContext(Dispatchers.IO) { nextStream.start(format, currentVolume) }
					if (resume) exo.play()
				} catch (error: CancellationException) {
					throw error
				} catch (error: Exception) {
					applyPlaybackError(selected, error)
				}
			}
		}
	}

	override fun setVolume(volume: Double) {
		currentVolume = volume.coerceIn(0.0, 1.0)
		playbackState.value = playbackState.value.copy(volume = currentVolume)
		val active = stream ?: return
		scope.launch(Dispatchers.IO) { active.setVolume(currentVolume) }
	}

	private fun ensurePlayer(): ExoPlayer {
		player?.let { return it }
		val processor = RaopAudioProcessor(::outputFormat, object : RaopAudioProcessor.Listener {
			override fun onFormatChanged(format: AudioProcessor.AudioFormat) {
				streamFormat = format
				pendingAudioFormat?.complete(format)
			}

			override fun onAudioData(
				format: AudioProcessor.AudioFormat,
				data: java.nio.ByteBuffer
			) {
				stream?.enqueuePcm(data)
			}
		})
		val renderersFactory = object : DefaultRenderersFactory(context) {
			override fun buildAudioSink(
				context: Context,
				enableFloatOutput: Boolean,
				enableAudioOutputPlaybackParams: Boolean
			): AudioSink = DefaultAudioSink.Builder(context)
				.setEnableFloatOutput(false)
				.setAudioProcessors(arrayOf(processor))
				.build()
		}.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
		return ExoPlayer.Builder(context, renderersFactory).build().apply {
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
				onPlayer {
					playbackState.value = playbackState.value.copy(
						status = CastStatus.Idle,
						positionSeconds = player?.duration?.coerceAtLeast(0L)?.div(1000.0) ?: 0.0,
						completionCount = playbackState.value.completionCount + 1
					)
				}
				scope.launch { streamMutex.withLock { closeStream() } }
			} else {
				publishPlayerState()
			}
		}

		override fun onIsPlayingChanged(isPlaying: Boolean) = publishPlayerState()

		override fun onPositionDiscontinuity(
			oldPosition: Player.PositionInfo,
			newPosition: Player.PositionInfo,
			reason: Int
		) = publishPlayerState()

		override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
			pendingAudioFormat?.completeExceptionally(error)
			receiver?.let { selected -> scope.launch { reportPlaybackError(selected, error) } }
		}
	}

	private fun outputFormat(): AudioProcessor.AudioFormat {
		val selected = receiver ?: throw IllegalStateException("No RAOP receiver selected")
		val sampleRate =
			selected.properties["sr"]?.toIntOrNull()?.takeIf { it in 8_000..192_000 } ?: 44_100
		val channels = selected.properties["ch"]?.toIntOrNull()?.takeIf { it in 1..2 } ?: 2
		return AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT)
	}

	private fun newStream(
		selected: RaopReceiver,
		title: String?,
		artist: String?,
		album: String?
	) = RaopStreamSession(
		receiver = selected,
		password = currentPassword,
		title = title,
		artist = artist,
		album = album,
		onAuthenticated = { passwordAccepted ->
			if (passwordAccepted) currentPassword?.let { password ->
				runCatching { credentialStore.put(selected.id, password) }
					.onFailure { Log.w(TAG, "Could not save RAOP receiver password", it) }
			}
		},
		onError = { error -> scope.launch { reportPlaybackError(selected, error) } }
	)

	private suspend fun closeStream() {
		val current = stream
		stream = null
		if (current != null) withContext(Dispatchers.IO) { current.close() }
	}

	private suspend fun reportPlaybackError(selected: RaopReceiver, error: Throwable) {
		streamMutex.withLock { applyPlaybackError(selected, error) }
	}

	private suspend fun applyPlaybackError(selected: RaopReceiver, error: Throwable) {
		Log.w(TAG, "RAOP playback failed", error)
		if (error is RaopAuthenticationException) credentialStore.remove(selected.id)
		closeStream()
		onPlayer { player?.pause() }
		connectionState.value = CastConnectionState.Error(
			error.message ?: "AirPlay playback failed"
		)
		playbackState.value = playbackState.value.copy(status = CastStatus.Idle)
	}

	private fun publishPlayerState() {
		onPlayer {
			val exo = player ?: return@onPlayer
			val status = when (exo.playbackState) {
				Player.STATE_BUFFERING -> CastStatus.Buffering
				Player.STATE_READY -> if (exo.isPlaying) CastStatus.Playing else CastStatus.Paused
				else -> CastStatus.Idle
			}
			playbackState.value = playbackState.value.copy(
				status = status,
				positionSeconds = exo.currentPosition.coerceAtLeast(0L) / 1000.0,
				durationSeconds = exo.duration.takeIf { it >= 0L }?.div(1000.0) ?: 0.0,
				volume = currentVolume
			)
		}
	}

	private fun updatePlaybackState(status: CastStatus) {
		onPlayer {
			val exo = player
			playbackState.value = playbackState.value.copy(
				status = status,
				positionSeconds = exo?.currentPosition?.coerceAtLeast(0L)?.div(1000.0) ?: 0.0,
				durationSeconds = exo?.duration?.takeIf { it >= 0L }?.div(1000.0) ?: 0.0,
				volume = currentVolume
			)
		}
	}

	private suspend fun resetPlayback() {
		closeStream()
		val oldPlayer = player
		player = null
		if (oldPlayer != null) onPlayer {
			oldPlayer.removeListener(playerListener)
			oldPlayer.release()
		}
		streamFormat = null
		pendingAudioFormat?.cancel()
		pendingAudioFormat = null
		currentUrl = null
	}

	private companion object {
		const val TAG = "RaopManager"
		const val FORMAT_TIMEOUT_MS = 15_000L
	}
}
