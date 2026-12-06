/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.scrobble

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import paige.navic.core.common.util.Logger
import paige.navic.database.dao.PendingScrobbleDao
import paige.navic.database.dao.SongDao
import paige.navic.database.entity.PendingScrobbleEntity
import paige.navic.database.entity.PendingScrobbleKind
import paige.navic.domain.sync.SyncActionQueue
import paige.navic.preferences.PreferenceManager
import kotlin.time.Clock

class ScrobbleService(
	private val preferenceManager: PreferenceManager,
	private val songDao: SongDao,
	private val pendingDao: PendingScrobbleDao,
	private val syncActionQueue: SyncActionQueue,
	private val listenBrainz: ListenBrainzTarget,
	private val lastFm: LastFmTarget
) {
	private val allTargets: List<ScrobbleTarget> = listOf(listenBrainz, lastFm)
	private val targets: List<ScrobbleTarget>
		get() = allTargets.filter { it.isConfigured }
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	val lastFmConfigured: Boolean
		get() = preferenceManager.lastFmApiKey.isNotBlank() &&
			preferenceManager.lastFmApiSecret.isNotBlank()

	val lastFmUsername: String
		get() = preferenceManager.lastFmUsername

	val lastFmConnected: Boolean
		get() = preferenceManager.lastFmSessionKey.isNotBlank()

	val lastFmAuthPending: Boolean
		get() = preferenceManager.lastFmAuthToken.isNotBlank()

	suspend fun nowPlaying(songId: String) {
		if (!preferenceManager.enableScrobbling) return
		val listen = resolve(songId) ?: return
		targets.forEach { target ->
			runCatching { target.submitNowPlaying(listen) }.onFailure {
				Logger.w("ScrobbleService", "${target.id}: now playing failed", it)
			}
		}
	}

	suspend fun scrobble(songId: String) = withContext(Dispatchers.IO) {
		if (!preferenceManager.enableScrobbling) return@withContext
		val listen = resolve(songId) ?: return@withContext
		var queued = false
		targets.forEach { target ->
			runCatching { target.submitListens(listOf(listen)) }.onFailure {
				Logger.w("ScrobbleService", "${target.id}: scrobble failed, queueing", it)
				queue(target.id, PendingScrobbleKind.LISTEN, listen)
				queued = true
			}
		}
		if (queued) syncActionQueue.schedule()
	}

	fun setLoved(songId: String, loved: Boolean) {
		scope.launch {
			if (!preferenceManager.enableScrobbling) return@launch
			if (!preferenceManager.loveOnStar) return@launch
			val listen = resolve(songId) ?: return@launch
			var queued = false
			targets.forEach { target ->
				runCatching { target.setLoved(listen, loved) }.onFailure {
					Logger.w("ScrobbleService", "${target.id}: love failed, queueing", it)
					queue(target.id, PendingScrobbleKind.LOVE, listen, loved)
					queued = true
				}
			}
			if (queued) syncActionQueue.schedule()
		}
	}

	suspend fun flushPending(): Result<Unit> = withContext(Dispatchers.IO) {
		if (!preferenceManager.enableScrobbling) return@withContext Result.success(Unit)
		val rows = runCatching { pendingDao.getAll() }.getOrElse {
			Logger.e("ScrobbleService", "could not read pending scrobbles", it)
			return@withContext Result.failure(it)
		}
		if (rows.isEmpty()) return@withContext Result.success(Unit)

		val configuredIds = targets.map { it.id }.toSet()
		val stale = rows.filter { it.target !in configuredIds }
		if (stale.isNotEmpty()) pendingDao.remove(stale.map { it.id })

		var failure: Throwable? = null
		targets.forEach { target ->
			val mine = rows.filter { it.target == target.id }
			if (mine.isEmpty()) return@forEach

			val listens = mine.filter { it.kind == PendingScrobbleKind.LISTEN }
			if (listens.isNotEmpty()) {
				runCatching { target.submitListens(listens.map { it.toListen() }) }
					.onSuccess { pendingDao.remove(listens.map { it.id }) }
					.onFailure {
						Logger.w("ScrobbleService", "${target.id}: pending listens failed", it)
						failure = it
					}
			}

			mine.filter { it.kind == PendingScrobbleKind.LOVE }.forEach { row ->
				runCatching { target.setLoved(row.toListen(), row.loved) }
					.onSuccess { pendingDao.remove(listOf(row.id)) }
					.onFailure {
						Logger.w("ScrobbleService", "${target.id}: pending love failed", it)
						failure = it
					}
			}
		}
		failure?.let { Result.failure(it) } ?: Result.success(Unit)
	}

	suspend fun validateListenBrainzToken(token: String): String? =
		runCatching { listenBrainz.validateToken(token) }
			.onFailure { Logger.w("ScrobbleService", "listenbrainz token check failed", it) }
			.getOrNull()

	suspend fun beginLastFmAuth(): String? =
		runCatching { lastFm.requestToken() }.onSuccess { preferenceManager.lastFmAuthToken = it }
			.onFailure { Logger.e("ScrobbleService", "could not start last.fm auth", it) }
			.getOrNull()
			?.let { "https://www.last.fm/api/auth/?api_key=${preferenceManager.lastFmApiKey}&token=$it" }

	suspend fun finishLastFmAuth(): Boolean {
		val token = preferenceManager.lastFmAuthToken
		if (token.isBlank()) return lastFmConnected
		return runCatching { lastFm.requestSession(token) }
			.onSuccess { preferenceManager.lastFmAuthToken = "" }
			.onFailure { Logger.w("ScrobbleService", "last.fm auth not finished", it) }
			.isSuccess
	}

	suspend fun disconnectLastFm() = withContext(Dispatchers.IO) {
		preferenceManager.lastFmSessionKey = ""
		preferenceManager.lastFmUsername = ""
		preferenceManager.lastFmAuthToken = ""
		pendingDao.removeByTarget(LastFmTarget.ID)
	}

	private suspend fun queue(
		target: String,
		kind: PendingScrobbleKind,
		listen: ScrobbleListen,
		loved: Boolean = false
	) {
		pendingDao.insert(
			PendingScrobbleEntity(
				target = target,
				kind = kind,
				artist = listen.artist,
				track = listen.track,
				album = listen.album,
				musicBrainzId = listen.musicBrainzId,
				listenedAt = listen.listenedAt,
				loved = loved
			)
		)
	}

	private suspend fun resolve(songId: String): ScrobbleListen? {
		val song = songDao.getSongById(songId) ?: return null
		val artist = song.artistName ?: song.artists.firstOrNull()?.name
		if (artist.isNullOrBlank() || song.title.isBlank()) return null
		return ScrobbleListen(
			artist = artist,
			track = song.title,
			album = song.albumTitle,
			musicBrainzId = song.musicBrainzId,
			listenedAt = Clock.System.now().epochSeconds
		)
	}

	private fun PendingScrobbleEntity.toListen() = ScrobbleListen(
		artist = artist,
		track = track,
		album = album,
		musicBrainzId = musicBrainzId,
		listenedAt = listenedAt
	)
}
