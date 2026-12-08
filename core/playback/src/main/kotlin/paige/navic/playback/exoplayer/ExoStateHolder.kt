/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.metadata.MetadataRenderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.flac.FlacExtractor
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.ogg.OggExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.ts.AdtsExtractor
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.wav.WavExtractor
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import paige.navic.core.common.util.Logger
import paige.navic.domain.cast.CastController
import paige.navic.domain.cast.CastPlayer
import paige.navic.domain.cast.LocalMediaServer
import paige.navic.domain.manager.playback.EqualizerManager
import paige.navic.domain.manager.session.DownloadState
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.repository.PlayerStateRepository
import paige.navic.domain.repository.QueueRepository
import paige.navic.domain.scrobble.ScrobbleService
import paige.navic.domain.sync.SyncActionQueue
import paige.navic.playback.PlaybackThread
import paige.navic.playback.exoplayer.impl.BetterShuffleOrder
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.playback.exoplayer.impl.library.MediaLibraryBrowser
import paige.navic.playback.exoplayer.impl.library.MediaSessionCallback
import paige.navic.playback.exoplayer.impl.listeners.DiscordIntegrationFactory
import paige.navic.playback.exoplayer.impl.listeners.ExoDiscordIntegration
import paige.navic.playback.exoplayer.impl.listeners.ScrobbleExoListener
import paige.navic.playback.exoplayer.impl.playback.ExoAudioGainProcessor
import paige.navic.playback.exoplayer.impl.playback.ExoEqualizerManager
import paige.navic.playback.exoplayer.impl.source.NavicMediaSourceFactory
import paige.navic.preferences.PreferenceManager
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

@OptIn(UnstableApi::class)
class ExoStateHolder(
	private val context: Context,
	private val preferenceManager: PreferenceManager,
	private val dataSource: NavicDataSource.NavicDataSourceFactory,
	private val mediaLibrary: MediaLibraryBrowser,
	private val stateRepository: PlayerStateRepository,
	private val queueRepository: QueueRepository,
	private val equalizerManager: EqualizerManager,
	private val reachability: ReachabilityFlow,
	private val syncActions: SyncActionQueue,
	private val sessionManager: SessionManager,
	private val scrobbleService: ScrobbleService,
	private val connectivityManager: ConnectivityManager,
	private val downloadManager: DownloadState,
	private val streamCacheManager: StreamCacheManager,
	private val playbackThread: PlaybackThread,
	private val castController: CastController,
	private val localMediaServer: LocalMediaServer,
	private val customLayoutLabels: PlayerCustomLayoutLabels,
	private val discordFactory: DiscordIntegrationFactory
) {
	private val mutex = Mutex()
	private val listenerScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
	private var equalizerJob: Job? = null
	private var exoEqualizerManager: ExoEqualizerManager? = null
	private var scrobbleListener: ScrobbleExoListener? = null
	private var discordIntegration: ExoDiscordIntegration? = null

	@Volatile
	private var isInitialized = false

	// ExoPlaybackService and AudioGainManager depends on these fields below
	lateinit var player: ExoPlayer
	lateinit var castPlayer: CastPlayer
	lateinit var routingPlayer: RoutingPlayer
	lateinit var mediaSession: MediaLibraryService.MediaLibrarySession
	private var mediaSessionCallback: MediaSessionCallback? = null

	var onSessionReleased: ((MediaLibraryService.MediaLibrarySession) -> Unit)? = null

	val gainProcessor = ExoAudioGainProcessor()

	val secondaryGainProcessor = ExoAudioGainProcessor()

	private val crossfadeDurationUs: Long
		get() = (preferenceManager.crossfadeDuration * C.MICROS_PER_SECOND).toLong()

	private val crossfadeConfiguration: ExoPlayer.CrossfadeConfiguration
		get() = if (crossfadeDurationUs > 0) {
			ExoPlayer.CrossfadeConfiguration(crossfadeDurationUs, crossfadePlanProvider)
		} else {
			ExoPlayer.CrossfadeConfiguration.OFF
		}

	// touching the player directly throws an IllegalStateException (one can't access another thread's)
	@Volatile
	private var shuffleEnabled = false

	private val crossfadePlanProvider = object : ExoPlayer.CrossfadePlanProvider {
		override fun getCrossfadeOverlapUs(fromMediaItem: MediaItem, toMediaItem: MediaItem): Long {
			if (shuffleEnabled) return C.TIME_UNSET
			val fromAlbum = fromMediaItem.mediaMetadata.extras?.getString(ALBUM_ID_EXTRA)
			val toAlbum = toMediaItem.mediaMetadata.extras?.getString(ALBUM_ID_EXTRA)
			return if (fromAlbum != null && fromAlbum == toAlbum) 0 else C.TIME_UNSET
		}
	}

	private val extractorsFactory = ExtractorsFactory {
		arrayOf(
			FlacExtractor(),
			WavExtractor(),
			FragmentedMp4Extractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			TsExtractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			Mp4Extractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			OggExtractor(),
			MatroskaExtractor(DefaultSubtitleParserFactory.UNSUPPORTED),
			AdtsExtractor(AdtsExtractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING),
			Mp3Extractor(Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING)
		)
	}

	private fun createAudioSink(
		context: Context,
		audioProcessors: Array<AudioProcessor>
	): AudioSink {
		val audioSinkBuilder = DefaultAudioSink.Builder(context)

		if (preferenceManager.floatOutputEnabled) {
			// using setAudioProcessors will indirectly use the default audio processor chain
			// which by default uses the silence skipper and playback speed audio processors,
			// they both don't work with anything that isn't 16 bit pcm,
			// so exoplayer (our fork) will just happily ignore the replaygain processor
			// that's why this below is being done
			audioSinkBuilder
				.setEnableFloatOutput(true)
				.setAudioProcessorChain(object : AudioProcessorChain {
					override fun getAudioProcessors(inputFormat: Format): Array<out AudioProcessor> {
						return audioProcessors
					}

					override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
						return PlaybackParameters.DEFAULT
					}

					override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean {
						return false
					}

					override fun getMediaDuration(playoutDuration: Long): Long {
						return playoutDuration
					}

					override fun getSkippedOutputFrameCount(): Long {
						return 0
					}
				})
		} else {
			audioSinkBuilder.setAudioProcessors(audioProcessors)
		}

		return audioSinkBuilder.build()
	}

	private fun createRenderers(context: Context): RenderersFactory {
		val audioSink = createAudioSink(context, arrayOf(gainProcessor))
		val secondaryAudioSink = createAudioSink(context, arrayOf(secondaryGainProcessor))

		return object : RenderersFactory {
			override fun createRenderers(
				eventHandler: Handler,
				videoRendererEventListener: VideoRendererEventListener,
				audioRendererEventListener: AudioRendererEventListener,
				textRendererOutput: TextOutput,
				metadataRendererOutput: MetadataOutput
			): Array<Renderer> {
				return arrayOf(
					FfmpegAudioRenderer(
						eventHandler,
						audioRendererEventListener,
						audioSink
					),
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

			override fun createSecondaryRenderer(
				renderer: Renderer,
				eventHandler: Handler,
				videoRendererEventListener: VideoRendererEventListener,
				audioRendererEventListener: AudioRendererEventListener,
				textRendererOutput: TextOutput,
				metadataRendererOutput: MetadataOutput
			): Renderer? {
				val sink = secondaryAudioSink
				return when (renderer) {
					is FfmpegAudioRenderer -> FfmpegAudioRenderer(
						eventHandler,
						audioRendererEventListener,
						sink
					)

					is MediaCodecAudioRenderer -> MediaCodecAudioRenderer(
						context,
						MediaCodecSelector.DEFAULT,
						eventHandler,
						audioRendererEventListener,
						sink
					)

					else -> null
				}
			}
		}
	}

	private fun makeButtons(player: Player) = buildList {
		add(
			CommandButton.Builder(
				if (player.shuffleModeEnabled) {
					CommandButton.ICON_SHUFFLE_ON
				} else {
					CommandButton.ICON_SHUFFLE_OFF
				}
			)
				.setDisplayName(customLayoutLabels.shuffle)
				.setSessionCommand(SessionCommand(COMMAND_SHUFFLE, Bundle.EMPTY))
				.build()
		)

		add(
			CommandButton.Builder(
				when (player.repeatMode) {
					Player.REPEAT_MODE_OFF -> CommandButton.ICON_REPEAT_OFF
					Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
					else -> CommandButton.ICON_REPEAT_ONE
				}
			)
				.setDisplayName(customLayoutLabels.repeat)
				.setSessionCommand(SessionCommand(COMMAND_REPEAT, Bundle.EMPTY))
				.build()
		)
	}

	private val loadControl: LoadControl = DefaultLoadControl.Builder().apply {
		setBufferDurationsMs(
			/* minBufferMs = */ 32_000,
			/* maxBufferMs = */ 64_000,
			/* bufferForPlaybackMs = */ 2_500,
			/* bufferForPlaybackAfterRebufferMs = */ 5_000
		)
		setBackBuffer(10_000, true)
	}.build()

	private suspend fun createPlayerInstance(): ExoPlayer = mutex.withLock {
		val mediaSourceFactory =
			NavicMediaSourceFactory(
				delegate = DefaultMediaSourceFactory(
					/* dataSourceFactory = */ dataSource,
					/* extractorsFactory = */ extractorsFactory
				),
				dataSourceFactory = dataSource,
				extractorsFactory = extractorsFactory,
				preferenceManager = preferenceManager,
				connectivityManager = connectivityManager,
				downloadManager = downloadManager,
				sessionManager = sessionManager,
				streamCacheManager = streamCacheManager
			)

		player = ExoPlayer.Builder(
			/* context = */ context,
			/* renderersFactory = */ createRenderers(context)
		).apply {
			setLooper(playbackThread.looper)
			setLoadControl(loadControl)
			setMediaSourceFactory(mediaSourceFactory)
			setHandleAudioBecomingNoisy(true)
			setWakeMode(C.WAKE_MODE_NETWORK)
			setCrossfadeConfiguration(crossfadeConfiguration)
		}.build()
			.apply {
				setAudioAttributes(
					AudioAttributes.Builder()
						.setUsage(C.USAGE_MEDIA)
						.setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
						.build(),
					true
				)

				trackSelectionParameters =
					trackSelectionParameters.buildUpon().setAudioOffloadPreferences(
						TrackSelectionParameters.AudioOffloadPreferences
							.Builder()
							.setIsGaplessSupportRequired(preferenceManager.gaplessPlayback)
							.setAudioOffloadMode(
								if (preferenceManager.audioOffload) {
									TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
								} else {
									TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
								}
							)
							.build()
					).build()
			}
			.also { player ->
				player.preloadConfiguration = ExoPlayer.PreloadConfiguration(
					10.seconds.toLong(DurationUnit.MICROSECONDS)
				)

				player.addListener(object : Player.Listener {
					override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
						shuffleEnabled = shuffleModeEnabled
						if (shuffleModeEnabled) {
							player.shuffleOrder = BetterShuffleOrder(
								player.mediaItemCount,
								player.currentMediaItemIndex
							)
						}
						mediaSession.setCustomLayout(makeButtons(player))
					}

					override fun onRepeatModeChanged(repeatMode: Int) {
						mediaSession.setCustomLayout(makeButtons(player))
					}
				})

				player.addListener(
					discordFactory.create(player).also { discordIntegration = it }
				)

				attachPlayerListeners(player)
			}

		return player
	}

	private fun attachPlayerListeners(player: ExoPlayer) {
		scrobbleListener = ScrobbleExoListener(
			player,
			reachability,
			syncActions,
			sessionManager,
			preferenceManager,
			scrobbleService
		)

		exoEqualizerManager = ExoEqualizerManager(equalizerManager, context).apply {
			player.addListener(this)
			applyEqualizerMode(equalizerManager.config.value.mode)
			equalizerJob = listenerScope.launch {
				equalizerManager.config.collect { updateConfig() }
			}
		}
	}

	private suspend fun createMediaSession(): MediaLibraryService.MediaLibrarySession =
		mutex.withLock {
			val sessionIntent = context.packageManager
				.getLaunchIntentForPackage(context.packageName)
				?.apply {
					flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
						Intent.FLAG_ACTIVITY_CLEAR_TOP
					putExtra(EXTRA_OPEN_NOW_PLAYING, true)
				}

			val sessionPendingIntent = PendingIntent.getActivity(
				context,
				0,
				sessionIntent,
				PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
			)

			this.routingPlayer.let {
				val callback = MediaSessionCallback(
					context,
					stateRepository,
					queueRepository,
					instance = it,
					library = mediaLibrary
				)
				mediaSessionCallback = callback
				mediaSession = MediaLibraryService.MediaLibrarySession.Builder(
					context,
					it,
					callback
				)
					.setPeriodicPositionUpdateEnabled(false) // fix android auto queue randomly jumping to the top
					.setSessionActivity(sessionPendingIntent)
					.setCustomLayout(makeButtons(it))
					.build()
			}

			return mediaSession
		}

	fun initState() = runBlocking(playbackThread.dispatcher) {
		if (isInitialized) return@runBlocking

		createPlayerInstance()

		castPlayer = CastPlayer(
			looper = playbackThread.looper,
			castController = castController,
			localMediaServer = localMediaServer
		)

		routingPlayer = RoutingPlayer(
			localPlayer = player,
			castPlayer = castPlayer,
			castController = castController
		)

		createMediaSession()

		// the service can start without the UI, so restore the last mode here too
		val savedState = stateRepository.getSavedState()
		val queue = queueRepository.load()
		player.shuffleModeEnabled = queue.shuffleEnabled
		player.repeatMode = savedState.repeatMode
		// seed our order so later playlist changes clone it instead of the default one
		player.shuffleOrder = BetterShuffleOrder(
			player.mediaItemCount,
			player.currentMediaItemIndex
		)

		isInitialized = !isInitialized
	}

	fun destroySession() = runBlocking(playbackThread.dispatcher) {
		if (!isInitialized) return@runBlocking

		equalizerJob?.cancel()
		equalizerJob = null
		exoEqualizerManager?.releaseEqualizer()
		exoEqualizerManager = null
		scrobbleListener?.release()
		scrobbleListener = null
		discordIntegration?.release()
		discordIntegration = null

		onSessionReleased?.invoke(mediaSession)

		mediaSessionCallback?.release()
		mediaSessionCallback = null

		mediaSession.let {
			it.player.stop()
			it.player.release()
			it.release()
		}
		isInitialized = !isInitialized
	}

	fun applyCrossfadeConfiguration() {
		if (!isInitialized) return

		Handler(playbackThread.looper).post {
			if (!isInitialized) return@post
			val configuration = crossfadeConfiguration
			player.setCrossfadeConfiguration(configuration)
			Logger.i(TAG, "crossfade ${configuration.durationUs / 1_000_000}s")
		}
	}

	fun reloadNetworkDataSource() {
		if (!isInitialized) return

		Handler(playbackThread.looper).post {
			if (!isInitialized) return@post

			val player = player
			val mediaItemIndex = player.currentMediaItemIndex
			val mediaItem = player.currentMediaItem ?: return@post
			if (mediaItemIndex == C.INDEX_UNSET) return@post

			val position = player.currentPosition.coerceAtLeast(0L)
			val playWhenReady = player.playWhenReady
			player.replaceMediaItem(mediaItemIndex, mediaItem)
			player.seekTo(mediaItemIndex, position)
			player.playWhenReady = playWhenReady
		}
	}

	companion object {
		private const val TAG = "ExoStateHolder"
		const val COMMAND_SHUFFLE = "COMMAND_SHUFFLE"
		const val COMMAND_REPEAT = "COMMAND_REPEAT"
		const val EXTRA_OPEN_NOW_PLAYING = "paige.navic.open_now_playing"

	}
}
