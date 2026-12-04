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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.database.dao.AlbumDao
import paige.navic.database.entity.QueueSong
import paige.navic.database.entity.toDomainSong
import paige.navic.database.entity.toQueueSong
import paige.navic.database.mapper.toDomainModel
import paige.navic.domain.manager.playback.AudioGainManager
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.model.DomainExplicitStatus
import paige.navic.domain.model.DomainSong
import paige.navic.domain.model.DomainSongArtist
import paige.navic.domain.model.settings.ExplicitContentPlayback
import paige.navic.domain.model.settings.ReplayGainMode
import paige.navic.domain.repository.QueueRepository
import paige.navic.domain.repository.SongRepository
import paige.navic.playback.exoplayer.impl.BetterShuffleOrder
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.HQ_ARTWORK_SIZE
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.buildCoverUri
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.Companion.buildSongUri
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.playback.exoplayer.impl.library.MediaSessionCallback.Companion.SHUFFLE_ORDER_KEY
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.core.PlayerUiState
import paige.navic.util.Logger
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
	private val downloadManager: DownloadManager,
	private val sessionManager: SessionManager,
	private val audioGainManager: AudioGainManager,
	private val streamCacheManager: StreamCacheManager,
	private val connectivityManager: ConnectivityManager,
	private val queueSongForId: (String) -> QueueSong?,
	private val rememberSong: (QueueSong) -> Unit,
	private val rememberQueueSongs: (List<QueueSong>) -> Unit,
	private val retainQueueSongs: (Collection<String>) -> Unit,
	private val albumDao: AlbumDao,
	private val songRepository: SongRepository,
	private val queueRepository: QueueRepository,
	private val requestAutoFill: () -> Unit
) : Player.Listener {
	private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
	private var progressJob: Job? = null
	private var loadingCollectionId: String? = null
	private val resolvingSongIds = mutableSetOf<String>()
	private var lastTimelineIds: List<String> = emptyList()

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

					scope.launch(Dispatchers.Main.immediate) {
						val currentSong = state.value.currentSong
						val isTranscoded = PlaybackTranscodeTracker.isTranscode(
							currentSong?.id ?: controller.currentMediaItem?.mediaId
						)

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
		val state = state.value
		val queue = state.activeQueue(queueRepository.songs.value)

		val currentIdx = state.activeIndex
		if (currentIdx !in queue.indices) return

		val currentSong = queue[currentIdx]
		if (!currentSong.isExplicit()) return

		Logger.i("MediaPlayer", "trying to skip unavailable song")

		// look for the next available song, wrapping around, but stop before
		// we loop back past our own starting point
		val nextAvailableIdx = (1..queue.size)
			.map { offset -> (currentIdx + offset) % queue.size }
			.firstOrNull { index -> !queue[index].isExplicit() }

		if (nextAvailableIdx == null) {
			Logger.i(
				"MediaPlayer",
				"pausing because this song is unavailable and there isn't anything to skip to"
			)
			controller.pause()
			return
		}

		val nextNormalIdx =
			if (state.isShuffled) state.shuffleOrder[nextAvailableIdx] else nextAvailableIdx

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

	private fun timelineIds(count: Int, index: Int, currentId: String?): List<String> {
		val known = queueRepository.ids.value
		if (known.size == count &&
			(index !in known.indices || currentId == null || known[index] == currentId)
		) {
			return known
		}
		return (0 until count).map { controller.getMediaItemAt(it).mediaId }
	}

	fun updateCurrentSong(mediaItem: MediaItem?) {
		val currentSong = mediaItem?.let { queueSongForId(it.mediaId) }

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
		state.update { current ->
			current.copy(
				isLoading = controller.playbackState == Player.STATE_BUFFERING,
				progress = current.progress,
				isPaused = (!controller.playWhenReady ||
					controller.playbackState == Player.STATE_ENDED ||
					controller.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE),
				isShuffleEnabled = controller.shuffleModeEnabled,
				shuffleOrder = playerShuffleOrder(),
				repeatMode = controller.repeatMode,
				currentIndex = controller.currentMediaItemIndex
			)
		}
		updateProgress()
	}

	private fun resolveQueueSongs(mediaIds: List<String>) {
		val unknown = mediaIds.withIndex()
			.filter {
				(_, id) -> queueSongForId(id) == null && resolvingSongIds.add(id)
			}
		if (unknown.isEmpty()) return

		scope.launch {
			// resolve in chunks so the queue fills in while playback already started
			unknown.chunked(RESOLVE_CHUNK_SIZE).forEach { chunk ->
				val ids = chunk.map { it.value }
				val songs = runCatching { songRepository.getQueueSongsByIds(ids) }
					.onFailure { Logger.e("MediaPlayer", "failed to resolve songs", it) }
					.getOrDefault(emptyList())

				resolvingSongIds.removeAll(ids.toSet())

				if (songs.isEmpty()) return@forEach

				rememberQueueSongs(songs)

				val songsById = songs.associateBy { it.id }
				val count = controller.mediaItemCount
				// skip items that already carry metadata
				val pending = chunk.filter { (index, id) ->
					index in 0 until count &&
						controller.getMediaItemAt(index).let {
							it.mediaId == id && it.mediaMetadata.title == null
						}
				}
				val replacements = withContext(Dispatchers.Default) {
					pending.mapNotNull { (index, id) ->
						songsById[id]?.let { index to it.toMediaItem() }
					}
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
					controller.replaceMediaItems(from, from + run.size, run)
					i = end
				}

				songs.firstOrNull { it.id == controller.currentMediaItem?.mediaId }
					?.let(rememberSong)
				updatePlaybackState()
			}
		}
	}

	private fun resolveCurrentSong(mediaId: String) {
		if (!resolvingSongIds.add(mediaId)) return

		scope.launch {
			val song =
				runCatching { songRepository.getQueueSongsByIds(listOf(mediaId)).firstOrNull() }
					.onFailure { Logger.e("MediaPlayer", "failed to resolve song", it) }
					.getOrNull()

			resolvingSongIds.remove(mediaId)

			if (song != null && controller.currentMediaItem?.mediaId == mediaId) {
				rememberSong(song)
			}
		}
	}

	private fun shuffledOrder(size: Int, startIndex: Int): List<Int> {
		if (size <= 0) return emptyList()

		return BetterShuffleOrder
			.createShuffledList(size, startIndex.coerceIn(0, size - 1))
			.toList()
	}

	private fun isValidOrder(order: List<Int>, size: Int): Boolean {
		if (size <= 0 || order.size != size) return false
		val seen = BooleanArray(size)
		for (index in order) {
			if (index !in 0 until size || seen[index]) return false
			seen[index] = true
		}
		return true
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

	private fun baseOrder(current: PlayerUiState): List<Int> =
		current.shuffleOrder
			.takeIf { isValidOrder(it, current.queueSize) }
			?: shuffledOrder(
				current.queueSize,
				current.currentIndex.coerceAtLeast(0)
			)

	fun insertOrder(insertAt: Int, count: Int): List<Int>? {
		val current = state.value
		if (!current.isShuffleEnabled || count <= 0) return null

		if (current.queueSize == 0) {
			val order = shuffledOrder(count, 0)
			state.update { it.copy(shuffleOrder = order) }
			queueRepository.setShuffle(true, order)
			return order
		}
		val base = baseOrder(current)
		val shifted = base.map { if (it >= insertAt) it + count else it }
		val currentDisplay = base.indexOf(current.currentIndex)
		val displayInsert =
			(if (currentDisplay >= 0) currentDisplay + 1 else shifted.size)
				.coerceIn(0, shifted.size)
		val order = shifted.toMutableList().apply {
			addAll(displayInsert, (insertAt until insertAt + count).toList())
		}
		state.update { it.copy(shuffleOrder = order) }
		queueRepository.setShuffle(true, order)
		return order
	}

	fun moveOrder(fromIndex: Int, toIndex: Int) {
		val current = state.value
		if (!current.isShuffled) return
		val order = current.shuffleOrder.toMutableList().apply {
			add(toIndex, removeAt(fromIndex))
		}
		state.update { it.copy(shuffleOrder = order) }
		queueRepository.setShuffle(true, order)
		pushOrder(order)
	}

	/** sends an order computed before a playlist mutation, once the player has caught up */
	fun pushOrder(order: List<Int>) {
		if (order.isEmpty() || order.size != controller.mediaItemCount) return
		sendShuffleCommand(order)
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

	override fun onMediaItemTransition(
		mediaItem: MediaItem?,
		reason: @Player.MediaItemTransitionReason Int
	) {
		updateCurrentSong(mediaItem)
		skipUnavailableSong()
		requestAutoFill()
	}

	override fun onIsPlayingChanged(isPlaying: Boolean) {
		if (isPlaying) {
			startProgressLoop()
		}

		val currentSong = state.value.currentSong
		val displayArtist = currentSong?.artists?.joinToString { it.name }
			?.ifBlank { currentSong.artistName }

		val intent =
			Intent("${context.packageName}.NOW_PLAYING_UPDATED").apply {
				setPackage(context.packageName)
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
		state.update { it.copy(isShuffleEnabled = shuffleModeEnabled) }
		queueRepository.setShuffle(shuffleModeEnabled, playerShuffleOrder())
	}

	override fun onRepeatModeChanged(repeatMode: Int) {
		state.update { it.copy(repeatMode = repeatMode) }
	}

	override fun onTimelineChanged(timeline: Timeline, reason: Int) {
		scope.launch {
			val currentId = controller.currentMediaItem?.mediaId
			val mediaIds = timelineIds(
				controller.mediaItemCount,
				controller.currentMediaItemIndex, currentId
			)

			val queue = mediaIds.mapNotNull(queueSongForId)
			val currentSong = currentId?.let(queueSongForId)?.toDomainSong()

			queueRepository.update(mediaIds, queue)

			if (mediaIds != lastTimelineIds) {
				lastTimelineIds = mediaIds
				retainQueueSongs(mediaIds)
				resolveQueueSongs(mediaIds)
			}
			if (currentId != null && currentSong == null) {
				resolveCurrentSong(currentId)
			}

			withContext(Dispatchers.Main.immediate) {
				state.update { current ->
					current.copy(
						queueSize = mediaIds.size
					)
				}
			}
		}
	}

	// only handles radio metadata
	override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
		val currentItem = controller.currentMediaItem ?: return
		val currentSong = currentItem.mediaId.let(queueSongForId)?.toDomainSong() ?: return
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
				rememberSong(updatedSong.toQueueSong())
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
					if (queueRepository.songs.value.let { queue ->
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

	private suspend fun getEstimateBitrate(): Int? {
		return withContext(Dispatchers.Main) {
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

fun QueueSong.toMediaItem(prefix: String? = null): MediaItem =
	buildMediaItem(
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
			setArtworkUri(artworkUri ?: coverArtId?.buildCoverUri(HQ_ARTWORK_SIZE))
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
