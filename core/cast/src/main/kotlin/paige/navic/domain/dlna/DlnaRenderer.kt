/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.dlna

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.time.Duration.Companion.milliseconds

/**
 * talks avtransport/renderingcontrol to a single upnp renderer. every call is
 * serialized because quite a few renderers drop overlapping soap requests.
 */
internal class DlnaRenderer(
	val avTransportControlUrl: String,
	val avTransportServiceType: String,
	val renderingControlControlUrl: String?,
	val renderingControlServiceType: String?,
	private val client: OkHttpClient
) {
	private val mutex = Mutex()

	data class PositionInfo(
		val positionSeconds: Double?,
		val durationSeconds: Double?,
		val trackUri: String?
	)

	suspend fun getTransportState(): String? =
		soap(
			avTransportServiceType,
			avTransportControlUrl,
			"GetTransportInfo",
			mapOf("InstanceID" to "0")
		)?.get("CurrentTransportState")

	suspend fun getPositionInfo(): PositionInfo? {
		val values = soap(
			avTransportServiceType,
			avTransportControlUrl,
			"GetPositionInfo",
			mapOf("InstanceID" to "0")
		) ?: return null
		return PositionInfo(
			positionSeconds = DlnaProtocol.parseTime(values["RelTime"]),
			durationSeconds = DlnaProtocol.parseTime(values["TrackDuration"]),
			trackUri = values["TrackURI"]?.takeIf { it.isNotBlank() && it != "NOT_IMPLEMENTED" }
		)
	}

	suspend fun getVolume(): Int? {
		val url = renderingControlControlUrl ?: return null
		val type = renderingControlServiceType ?: return null
		return soap(
			type,
			url,
			"GetVolume",
			mapOf("InstanceID" to "0", "Channel" to "Master")
		)?.get("CurrentVolume")?.toIntOrNull()
	}

	suspend fun setAvTransportUri(uri: String, metadata: String): Boolean {
		// renderers refuse a new uri while the previous item is still playing
		if (!awaitState(STOPPED_STATES, timeoutMs = 0)) {
			transportCommand("Stop")
			awaitState(STOPPED_STATES, timeoutMs = STATE_WAIT_MS)
		}
		return soap(
			avTransportServiceType,
			avTransportControlUrl,
			"SetAVTransportURI",
			mapOf(
				"InstanceID" to "0",
				"CurrentURI" to uri,
				"CurrentURIMetaData" to metadata
			)
		) != null
	}

	suspend fun setNextAvTransportUri(uri: String, metadata: String): Boolean =
		soap(
			avTransportServiceType,
			avTransportControlUrl,
			"SetNextAVTransportURI",
			mapOf(
				"InstanceID" to "0",
				"NextURI" to uri,
				"NextURIMetaData" to metadata
			)
		) != null

	suspend fun play(): Boolean {
		// a TRANSITIONING renderer is already starting; Play is redundant and
		// rejected by some of them (samsung answers 701 mid-transition)
		val state = getTransportState()
		if (state == null || state == TRANSITIONING || state == "PLAYING") return true
		return transportCommand("Play", "Speed" to "1")
	}

	suspend fun pause(): Boolean {
		val state = settledTransportState()
		if (state != null && state !in PLAYING_STATES) {
			Log.d(TAG, "Can't pause while $state")
			return false
		}
		return transportCommand("Pause")
	}

	suspend fun stop(): Boolean = transportCommand("Stop")

	suspend fun seek(seconds: Double): Boolean {
		val state = settledTransportState()
		if (state != null && state !in PLAYING_STATES) {
			Log.d(TAG, "Can't seek while $state")
			return false
		}
		val target = DlnaProtocol.formatTime(seconds)
		if (transportCommand("Seek", "Unit" to "REL_TIME", "Target" to target)) return true
		// a few renderers only take an absolute timer while streaming
		Log.d(TAG, "REL_TIME seek rejected, retrying with ABS_TIME")
		return transportCommand("Seek", "Unit" to "ABS_TIME", "Target" to target)
	}

	suspend fun setVolume(volume: Int): Boolean {
		val url = renderingControlControlUrl ?: return false
		val type = renderingControlServiceType ?: return false
		return soap(
			type,
			url,
			"SetVolume",
			mapOf(
				"InstanceID" to "0",
				"Channel" to "Master",
				"DesiredVolume" to volume.coerceIn(0, 100).toString()
			)
		) != null
	}

	private suspend fun transportCommand(
		action: String,
		vararg args: Pair<String, String>
	): Boolean = soap(
		avTransportServiceType,
		avTransportControlUrl,
		action,
		mapOf("InstanceID" to "0") + args.toMap()
	) != null

	private suspend fun awaitState(allowed: Set<String>, timeoutMs: Long): Boolean {
		val deadline = SystemClock.elapsedRealtime() + timeoutMs
		while (true) {
			// an unreadable state is not a reason to refuse the action
			val state = getTransportState() ?: return true
			if (state in allowed) return true
			if (SystemClock.elapsedRealtime() >= deadline) return false
			delay(STATE_POLL_MS.milliseconds)
		}
	}

	// transitions are rejected (701) until the renderer leaves TRANSITIONING
	private suspend fun settledTransportState(): String? {
		val deadline = SystemClock.elapsedRealtime() + STATE_WAIT_MS
		while (true) {
			val state = getTransportState() ?: return null
			if (state != TRANSITIONING) return state
			if (SystemClock.elapsedRealtime() >= deadline) return state
			delay(STATE_POLL_MS.milliseconds)
		}
	}

	private suspend fun soap(
		serviceType: String,
		controlUrl: String,
		action: String,
		args: Map<String, String>
	): Map<String, String>? = mutex.withLock {
		withContext(Dispatchers.IO) {
			try {
				val request = Request.Builder()
					.url(controlUrl)
					.header("Content-Type", "text/xml; charset=\"utf-8\"")
					.header("SOAPAction", DlnaProtocol.soapAction(serviceType, action))
					.post(
						DlnaProtocol.soapEnvelope(serviceType, action, args)
							.toRequestBody(XML_MEDIA_TYPE)
					)
					.build()

				client.newCall(request).execute().use { response ->
					val body = response.body?.string().orEmpty()
					if (!response.isSuccessful) {
						Log.w(
							TAG,
							"$action failed: HTTP ${response.code} ${body.take(MAX_ERROR_LOG)}"
						)
						return@withContext null
					}
					DlnaProtocol.parseSoapValues(body)
				}
			} catch (e: Exception) {
				Log.w(TAG, "$action failed", e)
				null
			}
		}
	}

	companion object {
		private const val TAG = "DlnaRenderer"
		private const val MAX_ERROR_LOG = 500
		private const val STATE_WAIT_MS = 2_000L
		private const val STATE_POLL_MS = 200L
		private const val TRANSITIONING = "TRANSITIONING"
		private val STOPPED_STATES = setOf("STOPPED", "NO_MEDIA_PRESENT")
		private val PLAYING_STATES = setOf("PLAYING", "PAUSED_PLAYBACK")
		private val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()
	}
}
