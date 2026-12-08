/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.core.common.util.Logger
import paige.navic.database.dao.AlbumDao
import paige.navic.database.entity.QueueSong
import paige.navic.database.entity.toDomainSong
import paige.navic.database.entity.toQueueSong
import paige.navic.database.mapper.toDomainModel
import paige.navic.domain.manager.playback.AudioGainManager
import paige.navic.domain.manager.session.DownloadState
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.model.DomainExplicitStatus
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongArtist
import paige.navic.domain.model.settings.ExplicitContentPlayback
import paige.navic.domain.model.settings.ReplayGainMode
import paige.navic.domain.model.state.PlaybackSource
import paige.navic.domain.model.state.PlayerUiState
import paige.navic.domain.repository.QueueRepository
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.HQ_ARTWORK_SIZE
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.buildCoverUri
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.buildSongUri
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.playback.exoplayer.impl.library.MediaSessionCallback.Companion.SHUFFLE_ORDER_KEY
import paige.navic.preferences.PreferenceManager
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal const val ALBUM_ID_EXTRA = "paige.navic.albumId"

private const val RESOLVE_CHUNK_SIZE = 500

@androidx.annotation.OptIn(UnstableApi::class)
class ExoControllerHandler(
	private val context: Context,
	private val controller: MediaController,
	private val state: MutableStateFlow<PlayerUiState>,
	private val preferenceManager: PreferenceManager,
	private val downloadManager: DownloadState,
	private val sessionManager: SessionManager,
	private val audioGainManager: AudioGainManager,
	private val streamCacheManager: StreamCacheManager,
	private val connectivityManager: ConnectivityManager,
	private val albumDao: AlbumDao,
	private val songRepository: SongRepository,
	private val queueRepository: QueueRepository,
	private val requestAutoFill: () -> Unit,
	private val isRestoring: () -> Boolean,
	private val isQueueLoading: () -> Boolean
) : Player.Listener {
	private companion object {
		private const val TAG = "ControllerHandler"
	}

	private data class PlayerQueueSnapshot(
		val ids: List<String>,
		val shuffleEnabled: Boolean,
		val shuffleOrder: List<Int>
	)

	private val playbackDispatcher = Handler(controller.applicationLooper).asCoroutineDispatcher()
	private val scope = CoroutineScope(playbackDispatcher + SupervisorJob())
	private var progressJob: Job? = null
	private var loadingCollectionId: String? = null
	private val resolvingSongIds = mutableSetOf<String>()
	private var lastTimelineIds: List<String> = emptyList()
	private var pendingShuffleOrder: List<Int>? = null
	private val playerQueue = MutableStateFlow(
		PlayerQueueSnapshot(
			ids = emptyList(),
			shuffleEnabled = false,
			shuffleOrder = emptyList()
		)
	)

	init {
		refreshPlayerQueue()
		scope.launch {
			playerQueue
				.filter { !isRestoring() && !isQueueLoading() }
				.collect { syncQueue(it) }
		}
	}

	private fun startProgressLoop() {
		progressJob?.cancel()
		progressJob = scope.launch {
			while (controller.isPlaying) {
				val duration = controller.effectiveDurationMs()
				if (duration > 0) {
					val progress =
						(controller.currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
					state.update { it.copy(progress = progress) }
				}
				delay(200.milliseconds)
			}
		}
	}

	fun release() {
		progressJob?.cancel()
		scope.cancel()
	}

	override fun onTracksChanged(tracks: Tracks) {
		val audioGroups =
			tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
		if (audioGroups != null) {
			for (i in 0 until audioGroups.length) {
				if (audioGroups.isTrackSelected(i)) {
					val format = audioGroups.getTrackFormat(i)
					Logger.i("MediaPlayer", "active track format: $format")

					scope.launch {
						val currentSong = state.value.currentSong
						val songId = currentSong?.id ?: controller.currentMediaItem?.mediaId
						val isTranscoded = PlaybackTranscodeTracker.isTranscode(songId)
						val playbackSource = resolvePlaybackSource(songId)

						state.update { current ->
							current.copy(
								playbackBitrate = format.bitrate.takeIf { it != Format.NO_VALUE }
									?: format.averageBitrate.takeIf { it != Format.NO_VALUE }
									?: if (isTranscoded) {
										getEstimateBitrate()
									} else {
										currentSong?.bitRate?.times(1000)
									},
								playbackSampleRate = format.sampleRate
									.takeIf { it != Format.NO_VALUE }
									?: currentSong?.sampleRate,
								playbackMimeType = format.sampleMimeType,
								playbackBitDepth = if (isTranscoded) {
									format.pcmEncoding.toBitDepth()
								} else {
									currentSong?.bitDepth ?: format.pcmEncoding.toBitDepth()
								},
								playbackSource = playbackSource,
								isTranscode = isTranscoded
							)
						}
					}
					break
				}
			}
		}
	}

	/**
	 * strategically skip around in the queue until the
	 * current song is available while avoiding infinite
	 * loops
	 *
	 * this **INTENTIONALLY** does not check for if the song
	 * is not downloaded and if the device is offline
	 *
	 * this used to check for that but because there have
	 * been cases where the device is falsely identified
	 * as being offline that's no longer the case, so we
	 * just try to play the song anyway
	 */
	private fun skipUnavailableSong() {
		val queue = queueRepository.state.value
		val songs = queue.displaySongs()

		val currentIdx = queue.displayIndex(state.value.currentIndex)
		if (currentIdx !in songs.indices) return

		val currentSong = songs[currentIdx]
		if (!currentSong.isExplicit()) return

		Logger.i("MediaPlayer", "trying to skip unavailable song")

		// look for the next available song, wrapping around, but stop before
		// we loop back past our own starting point
		val nextAvailableIdx = (1..songs.size)
			.map { offset -> (currentIdx + offset) % songs.size }
			.firstOrNull { index -> !songs[index].isExplicit() }

		if (nextAvailableIdx == null) {
			Logger.i(
				"MediaPlayer",
				"pausing because this song is unavailable and there isn't anything to skip to"
			)
			controller.pause()
			return
		}

		val nextNormalIdx = queue.normalIndex(nextAvailableIdx)

		if (nextAvailableIdx <= currentIdx) {
			Logger.i(
				"MediaPlayer",
				"skipping and pausing because the last song in the queue was unavailable"
			)
			controller.seekTo(nextNormalIdx, 0L)
			controller.pause()
		} else {
			// just skip to the next song
			controller.seekTo(nextNormalIdx, 0L)
		}
	}

	private fun refreshPlayerQueue(orderOverride: List<Int>? = null) {
		playerQueue.value = PlayerQueueSnapshot(
			ids = (0 until controller.mediaItemCount)
				.map { controller.getMediaItemAt(it).mediaId },
			shuffleEnabled = controller.shuffleModeEnabled,
			shuffleOrder = orderOverride ?: playerShuffleOrder()
		)
	}

	fun refreshQueue() {
		refreshPlayerQueue()
		scope.launch { syncQueue(playerQueue.value) }
	}

	fun updateCurrentSong(mediaItem: MediaItem?) {
		state.update { it.copy(currentIndex = controller.currentMediaItemIndex) }
		val currentSong = mediaItem?.let { queueRepository.songForId(it.mediaId) }

		val derivedCollection = currentSong?.let { song ->
			val stateCollection = state.value.currentCollection

			if (stateCollection?.id == song.albumId.toString()) {
				stateCollection
			} else {
				refreshCollection(song.albumId.toString())
				null
			}
		}

		currentSong?.toDomainSong()?.let { song ->
			applyAudioGain(song)
			state.update {
				it.copy(
					currentSong = song,
					currentCollection = derivedCollection ?: it.currentCollection,
					isTranscode = PlaybackTranscodeTracker.isTranscode(
						song.id
					)
				)
			}
		}
	}

	fun updatePlaybackState() {
		scope.launch {
			val isLoading = controller.playbackState == Player.STATE_BUFFERING
			val isPaused = (!controller.playWhenReady ||
				controller.playbackState == Player.STATE_ENDED ||
				controller.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
			state.update { current ->
				current.copy(
					isLoading = isLoading,
					progress = current.progress,
					isPaused = isPaused,
					repeatMode = controller.repeatMode,
					currentIndex = controller.currentMediaItemIndex
				)
			}
			updateProgress()
			sendWidgetIntent(isLoading, !isPaused)
		}
	}

	private suspend fun syncQueue(snapshot: PlayerQueueSnapshot) {
		withContext(Dispatchers.IO) {
			Logger.d(TAG, "syncQueue! expensive call")
			queueRepository.sync(
				ids = snapshot.ids,
				songs = snapshot.ids.mapNotNull(queueRepository::songForId),
				shuffleEnabled = snapshot.shuffleEnabled,
				shuffleOrder = snapshot.shuffleOrder
			)
			if (snapshot.ids != lastTimelineIds) {
				lastTimelineIds = snapshot.ids
				resolveQueueSongs(snapshot.ids)
			}
		}
	}

	private suspend fun resolveQueueSongs(mediaIds: List<String>) {
		// a restored queue only carries a uri per item, so what still needs
		// metadata is decided by the timeline, not by what the cache knows
		val bare = withContext(playbackDispatcher) {
			val count = controller.mediaItemCount
			mediaIds.withIndex().filter { (index, id) ->
				index in 0 until count &&
					controller.getMediaItemAt(index).let {
						it.mediaId == id && it.mediaMetadata.title == null
					}
			}
		}
		val unknown = bare.filter { (_, id) -> resolvingSongIds.add(id) }
		if (unknown.isEmpty()) return

		// resolve in chunks so the queue fills in while playback already started
		unknown.chunked(RESOLVE_CHUNK_SIZE).forEach { chunk ->
			val ids = chunk.map { it.value }
			val missing = ids.filter { queueRepository.songForId(it) == null }
			if (missing.isNotEmpty()) {
				val songs = runCatching { songRepository.getQueueSongsByIds(missing) }
					.onFailure { Logger.e("MediaPlayer", "failed to resolve songs", it) }
					.getOrDefault(emptyList())
				queueRepository.rememberSongs(songs)
			}

			resolvingSongIds.removeAll(ids.toSet())

			val pending = withContext(playbackDispatcher) {
				val count = controller.mediaItemCount
				// skip items that already carry metadata
				chunk.filter { (index, id) ->
					index in 0 until count &&
						controller.getMediaItemAt(index).let {
							it.mediaId == id && it.mediaMetadata.title == null
						}
				}
			}
			val replacements = pending.mapNotNull { (index, id) ->
				queueRepository.songForId(id)?.let { index to it.toMediaItem(context) }
			}

			var i = 0
			while (i < replacements.size) {
				val from = replacements[i].first
				var end = i + 1
				while (end < replacements.size &&
					replacements[end].first == replacements[end - 1].first + 1
				) {
					end++
				}
				val run = replacements.subList(i, end).map { it.second }
				withContext(playbackDispatcher) {
					controller.replaceMediaItems(from, from + run.size, run)
				}
				i = end
			}

			withContext(playbackDispatcher) {
				updatePlaybackState()
			}
		}
	}

	private fun resolveCurrentSong(mediaId: String) {
		if (!resolvingSongIds.add(mediaId)) return

		scope.launch {
			val song = withContext(Dispatchers.IO) {
				runCatching { songRepository.getQueueSongsByIds(listOf(mediaId)).firstOrNull() }
					.onFailure { Logger.e("MediaPlayer", "failed to resolve song", it) }
					.getOrNull()
			}

			resolvingSongIds.remove(mediaId)

			if (song != null && controller.currentMediaItem?.mediaId == mediaId) {
				queueRepository.rememberSong(song)
			}
		}
	}

	private fun playerShuffleOrder(): List<Int> {
		val timeline = controller.currentTimeline
		if (timeline.isEmpty) return emptyList()
		val order = ArrayList<Int>(timeline.windowCount)
		var index = timeline.getFirstWindowIndex(true)
		while (index != C.INDEX_UNSET && order.size < timeline.windowCount) {
			order.add(index)
			index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
		}
		return order
	}

	/** sends an order computed before a playlist mutation, once the player has caught up */
	fun pushOrder(order: List<Int>) {
		if (order.isEmpty() || order == playerShuffleOrder()) return
		pendingShuffleOrder = order
		val pending = pendingShuffleOrder ?: return
		if (pending.size != controller.mediaItemCount) return
		pendingShuffleOrder = null
		sendShuffleCommand(pending)
	}

	private fun sendShuffleCommand(order: List<Int>) {
		controller.sendCustomCommand(
			SessionCommand(ExoStateHolder.COMMAND_SHUFFLE, Bundle.EMPTY),
			Bundle().apply {
				putIntArray(SHUFFLE_ORDER_KEY, order.toIntArray())
			}
		)
	}

	private fun refreshCollection(albumId: String) {
		if (loadingCollectionId == albumId) return
		loadingCollectionId = albumId

		scope.launch {
			runCatching {
				val album = albumDao.getAlbumById(albumId)

				state.update { it.copy(currentCollection = album?.toDomainModel()) }
			}.onFailure {
				loadingCollectionId = null
			}
		}
	}

	private fun sendWidgetIntent(
		isLoading: Boolean,
		isPlaying: Boolean
	) {
		val currentSong = state.value.currentSong
		val displayArtist = currentSong?.artists?.joinToString { it.name }
			?.ifBlank { currentSong.artistName }

		val intent =
			Intent("${context.packageName}.NOW_PLAYING_UPDATED").apply {
				setPackage(context.packageName)
				putExtra("isLoading", isLoading)
				putExtra("isPlaying", isPlaying)
				putExtra(
					"title",
					currentSong?.title ?: "Unknown song"
				)
				putExtra(
					"artist",
					displayArtist ?: "Unknown artist"
				)
				putExtra(
					"artUrl",
					currentSong?.coverArtId?.let { id ->
						downloadManager.getCoverArtFile(id)
							?.toUri()
							?.toString()
							?: sessionManager.getCoverArtUrl(id)
					})
			}

		context.sendBroadcast(intent)
	}

	override fun onMediaItemTransition(
		mediaItem: MediaItem?,
		reason: @Player.MediaItemTransitionReason Int
	) {
		updateCurrentSong(mediaItem)
		skipUnavailableSong()
		requestAutoFill()
		updatePlaybackState()
	}

	override fun onIsPlayingChanged(isPlaying: Boolean) {
		if (isPlaying) {
			startProgressLoop()
		}
		updatePlaybackState()
	}

	override fun onPlaybackStateChanged(playbackState: Int) {
		updatePlaybackState()
	}

	override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
		updatePlaybackState()
	}

	override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
		updatePlaybackState()
	}

	override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
		val order = playerShuffleOrder()
		scope.launch {
			withContext(Dispatchers.IO) {
				queueRepository.syncShuffleStateOnly(shuffleModeEnabled, order)
			}
		}
	}

	override fun onRepeatModeChanged(repeatMode: Int) {
		state.update { it.copy(repeatMode = repeatMode) }
	}

	override fun onTimelineChanged(timeline: Timeline, reason: Int) {
		val currentId = controller.currentMediaItem?.mediaId
		val pending = pendingShuffleOrder
			?.takeIf { it.size == controller.mediaItemCount }

		if (pending != null) {
			pendingShuffleOrder = null
			sendShuffleCommand(pending)
		}

		refreshPlayerQueue(pending)

		if (currentId != null && queueRepository.songForId(currentId) == null) {
			resolveCurrentSong(currentId)
		}

		state.update { it.copy(currentIndex = controller.currentMediaItemIndex) }
	}

	// only handles radio metadata
	override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
		val currentItem = controller.currentMediaItem ?: return
		val currentSong =
			currentItem.mediaId.let(queueRepository::songForId)?.toDomainSong() ?: return
		if (currentSong.id.startsWith("radio_")) {
			val rawTitle = mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
			val rawArtist = mediaMetadata.artist?.toString()
				?.takeIf { it.isNotBlank() && it != "Live Radio" }
				?: mediaMetadata.subtitle?.toString()
					?.takeIf { it.isNotBlank() && it != "Live Radio" }

			val (parsedArtist, parsedTitle) = if (rawTitle != null) {
				val parts = rawTitle.split(" - ", limit = 2)
				if (parts.size == 2) {
					parts[0].trim() to parts[1].trim()
				} else if (rawArtist != null) {
					rawArtist to rawTitle
				} else {
					"Live Radio" to rawTitle
				}
			} else {
				currentSong.artistName to currentSong.title
			}

			val updatedSong = currentSong.copy(
				artistName = parsedArtist,
				title = parsedTitle
			)

			if (updatedSong != currentSong) {
				queueRepository.rememberSong(updatedSong.toQueueSong())
				updatePlaybackState()
			}
		}
	}

	private fun applyAudioGain(song: DomainSong) = audioGainManager.apply {
		setAmplifierValues(preferenceManager.rgAmpGain, preferenceManager.ampGain)
		setPreventClipping(preferenceManager.preventClipping)

		if (preferenceManager.replayGainMode != ReplayGainMode.Off) {
			val replayGain = song.replayGain

			if (replayGain != null) {
				setReplayGainMetadata(replayGain)

				if (preferenceManager.replayGainMode != ReplayGainMode.Dynamic) {
					applyGainMode(preferenceManager.replayGainMode)
				} else {
					if (queueRepository.state.value.songs.let { queue ->
							queue.isNotEmpty() && queue.all { it.albumId == song.albumId }
						}
					) {
						applyGainMode(ReplayGainMode.Album)
					} else {
						applyGainMode(ReplayGainMode.Track)
					}
				}

				return@apply
			}

			setReplayGainMetadata(null)
			return@apply
		}
		resetGain()
	}

	private suspend fun resolvePlaybackSource(songId: String?): PlaybackSource {
		if (songId == null) return PlaybackSource.Streaming
		if (downloadManager.downloadedSongs.value.containsKey(songId)) {
			return PlaybackSource.Downloaded
		}

		val (bitrateKbps, format) = NavicDataSource.getCurrentQuality(
			preferenceManager,
			connectivityManager
		)
		return withContext(Dispatchers.IO) {
			if (streamCacheManager.isSongCached(songId, bitrateKbps, format)) {
				PlaybackSource.Cached
			} else {
				PlaybackSource.Streaming
			}
		}
	}

	private suspend fun getEstimateBitrate(): Int? {
		return withContext(playbackDispatcher) {
			val currentItem = controller.currentMediaItem ?: return@withContext null

			val duration = (currentItem.mediaMetadata.durationMs?.div(1000))
				?: return@withContext null

			return@withContext state.value.currentSong?.let { song ->
				val (bitrateKbps, format) = NavicDataSource.getCurrentQuality(
					preferenceManager,
					connectivityManager
				)
				val fileSize = runCatching {
					downloadManager.getDownloadedFilePath(song.id)?.toFile()
						?.length()
						?.takeIf { it > 0L }
				}.getOrNull()
					?: streamCacheManager.getSongFileSize(song.id, bitrateKbps, format)
					?: streamCacheManager.getTranscodeFileSize(song.id, bitrateKbps, format)
					?: return@let bitrateKbps.takeIf { it > 0 }?.times(1000)

				if (duration <= 0 || fileSize <= 0) return@let null
				((fileSize * 8) / duration).toInt()
			}
		}
	}

	fun setPlaybackSpeed(value: Float) {
		controller.playbackParameters = PlaybackParameters(
			value,
			if (state.value.preservePitch) 1f else value
		)
		state.update { it.copy(playbackSpeed = value) }
	}

	fun setPreservePitch(value: Boolean) {
		controller.playbackParameters = PlaybackParameters(
			state.value.playbackSpeed,
			if (value) 1f else state.value.playbackSpeed
		)
		state.update { it.copy(preservePitch = value) }
	}

	fun seek(normalized: Float) {
		val target = (controller.effectiveDurationMs() * normalized).toLong()
		controller.seekTo(target)
		state.update { it.copy(progress = normalized) }
	}

	fun seek(positionMs: Long) {
		val duration = controller.effectiveDurationMs()
		val progress = (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
		controller.seekTo(positionMs)
		state.update { it.copy(progress = progress) }
	}

	private fun updateProgress() {
		val duration = controller.effectiveDurationMs()
		if (duration > 0) {
			val pos = controller.currentPosition
			val progress = (pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
			state.update { it.copy(progress = progress) }
		}
	}

	private fun QueueSong.isExplicit(): Boolean {
		return this.explicitStatus == DomainExplicitStatus.Explicit
			&& preferenceManager.explicitContentPlayback != ExplicitContentPlayback.Allowed
	}
}


private fun String.toFile() = File(this)

private fun Int.toBitDepth() = when (this) {
	C.ENCODING_PCM_8BIT -> 8
	C.ENCODING_PCM_16BIT -> 16
	C.ENCODING_PCM_24BIT -> 24
	C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
	else -> -1
}

fun Player.effectiveDurationMs(): Long {
	return duration.takeIf { it > 0 }
		?: currentMediaItem?.mediaMetadata?.durationMs
		?: 0L
}

fun QueueSong.toMediaItem(context: Context, prefix: String? = null): MediaItem =
	buildMediaItem(
		applicationId = context.packageName,
		id = id,
		title = title,
		artistName = artistName,
		albumTitle = albumTitle,
		albumId = albumId,
		coverArtId = coverArtId,
		duration = duration,
		filePath = filePath,
		artists = artists,
		albumArtists = albumArtists,
		prefix = prefix
	)

// playable before the song metadata is resolved from the database
internal fun String.toBareMediaItem(): MediaItem =
	MediaItem.Builder()
		.setUri(buildSongUri())
		.setMediaId(this)
		.build()

private fun buildMediaItem(
	applicationId: String,
	id: String,
	title: String,
	artistName: String?,
	albumTitle: String?,
	albumId: String?,
	coverArtId: String?,
	duration: Duration,
	filePath: String?,
	artists: List<DomainSongArtist>,
	albumArtists: List<DomainSongArtist>,
	prefix: String? = null,
	artworkUri: Uri? = null
): MediaItem {
	val displayArtist = artists.joinToString { it.name }.ifBlank { artistName }
	val albumArtistName = albumArtists.joinToString { it.name }.ifBlank { artistName }

	val metadataBuilder = MediaMetadata.Builder()
		.apply {
			setTitle(title)
			setSubtitle(displayArtist)
			setArtist(displayArtist)
			setAlbumArtist(albumArtistName)
			setAlbumTitle(albumTitle)
			setDurationMs(duration.inWholeMilliseconds)
			setArtworkUri(artworkUri ?: coverArtId?.buildCoverUri(applicationId, HQ_ARTWORK_SIZE))
			setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
			setIsBrowsable(false)
			setIsPlayable(true)
			setExtras(
				Bundle().apply { putString(ALBUM_ID_EXTRA, albumId) }
			)
		}

	val metadata = metadataBuilder.build()

	val uri = when {
		id.startsWith("radio_") && !filePath.isNullOrEmpty() -> filePath.toUri()
		else -> id.buildSongUri()
	}

	val builder = MediaItem.Builder()
		.setUri(uri)
		.setMediaId(
			prefix?.let { "$it:$id" } ?: id
		)

	if (!id.startsWith("radio_")) {
		builder.setMediaMetadata(metadata)
	}

	if (id.startsWith("radio_")) {
		builder.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build())
	}

	return builder.build()
}
