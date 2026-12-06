/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.dlna

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale
import kotlin.math.abs

// no android imports here so the wire formats can be unit tested on the jvm
internal object DlnaProtocol {
	private const val END_TOLERANCE_SECONDS = 10.0
	private const val SEEK_SETTLE_SECONDS = 5.0
	private const val SEEK_TIMEOUT_MS = 4_000L
	fun soapEnvelope(
		serviceType: String,
		action: String,
		args: Map<String, String>
	): String = buildString {
		append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n")
		append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
		append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
		append("<s:Body>")
		append("<u:").append(action)
		append(" xmlns:u=\"").append(escapeXml(serviceType)).append("\">")
		args.forEach { (name, value) ->
			append('<').append(name).append('>')
			append(escapeXml(value))
			append("</").append(name).append('>')
		}
		append("</u:").append(action).append('>')
		append("</s:Body></s:Envelope>")
	}

	fun soapAction(serviceType: String, action: String): String = "\"$serviceType#$action\""

	fun didlMetadata(
		title: String?,
		artist: String?,
		album: String?,
		url: String,
		mimeType: String,
		coverUrl: String?
	): String = buildString {
		append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
		append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
		append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
		append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" ")
		append("xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">")
		append("<item id=\"0\" parentID=\"0\" restricted=\"1\">")
		append("<dc:title>")
		append(escapeXml(title?.takeIf { it.isNotBlank() } ?: "Unknown"))
		append("</dc:title>")
		if (!artist.isNullOrBlank()) {
			append("<dc:creator>").append(escapeXml(artist)).append("</dc:creator>")
			append("<upnp:artist>").append(escapeXml(artist)).append("</upnp:artist>")
		}
		if (!album.isNullOrBlank()) {
			append("<upnp:album>").append(escapeXml(album)).append("</upnp:album>")
		}
		append("<upnp:class>object.item.audioItem.musicTrack</upnp:class>")
		// renderers only offer seek when the resource advertises byte seeking,
		// the http headers alone are not enough
		append("<res protocolInfo=\"http-get:*:")
		append(escapeXml(mimeType))
		append(":DLNA.ORG_OP=01;DLNA.ORG_CI=0;")
		append("DLNA.ORG_FLAGS=01700000000000000000000000000000\">")
		append(escapeXml(url))
		append("</res>")
		if (!coverUrl.isNullOrBlank()) {
			append("<upnp:albumArtURI dlna:profileID=\"JPEG_TN\">")
			append(escapeXml(coverUrl))
			append("</upnp:albumArtURI>")
		}
		append("</item></DIDL-Lite>")
	}

	fun formatTime(seconds: Double): String {
		val total = seconds.coerceAtLeast(0.0).toLong()
		return String.format(
			Locale.US,
			"%02d:%02d:%02d",
			total / 3600,
			(total % 3600) / 60,
			total % 60
		)
	}

	fun parseTime(value: String?): Double? {
		val text = value?.trim()
			?.takeIf { it.isNotEmpty() && it != "NOT_IMPLEMENTED" }
			?: return null
		val parts = text.split(":")
		if (parts.size < 2 || parts.size > 3) return null
		val numbers = parts.map { it.toDoubleOrNull() ?: return null }
		return when (numbers.size) {
			2 -> numbers[0] * 60 + numbers[1]
			3 -> numbers[0] * 3600 + numbers[1] * 60 + numbers[2]
			else -> null
		}
	}

	// avtransport has no end-of-track signal, only a move to stopped, so the last
	// position seen while playing has to prove the track actually finished
	fun trackCompleted(
		previousTransportState: String?,
		transportState: String?,
		positionSeconds: Double?,
		durationSeconds: Double?
	): Boolean {
		val wasPlaying = previousTransportState == "PLAYING" ||
			previousTransportState == "TRANSITIONING"
		val stopped = transportState == "STOPPED" || transportState == "NO_MEDIA_PRESENT"
		if (!wasPlaying || !stopped) return false
		val position = positionSeconds ?: return false
		val duration = durationSeconds?.takeIf { it > 0.0 } ?: return false
		return position >= duration - END_TOLERANCE_SECONDS
	}

	// right after a seek some renderers keep reporting the old position for a
	// while; the requested one is kept until the poll catches up or gives up
	fun polledPositionIsSettled(
		pendingTarget: Double,
		pendingAtMs: Long,
		nowMs: Long,
		polledSeconds: Double,
		terminal: Boolean
	): Boolean = terminal ||
		abs(polledSeconds - pendingTarget) <= SEEK_SETTLE_SECONDS ||
		nowMs - pendingAtMs > SEEK_TIMEOUT_MS

	fun parseSsdpHeaders(response: String): Map<String, String> = response.lineSequence()
		.drop(1)
		.map { it.trim() }
		.filter { it.contains(":") }
		.associate {
			it.substringBefore(":").trim().lowercase() to it.substringAfter(":").trim()
		}

	fun parseSoapValues(xml: String): Map<String, String> {
		val parser = XmlPullParserFactory.newInstance().newPullParser()
		parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
		parser.setInput(StringReader(xml))

		val values = mutableMapOf<String, String>()
		var event = parser.eventType
		while (event != XmlPullParser.END_DOCUMENT) {
			if (event == XmlPullParser.START_TAG) {
				val name = parser.name.substringAfter(':')
				// skip the envelope/body/response wrappers, keep the fields inside
				if (name.endsWith("Envelope") || name == "Body" || name.endsWith("Response")) {
					event = parser.next()
				} else {
					values[name] = parser.nextText().trim()
					event = parser.eventType
				}
			} else {
				event = parser.next()
			}
		}
		return values
	}

	fun escapeXml(text: String): String = buildString(text.length) {
		text.forEach { c ->
			when (c) {
				'&' -> append("&amp;")
				'<' -> append("&lt;")
				'>' -> append("&gt;")
				'"' -> append("&quot;")
				'\'' -> append("&apos;")
				else -> append(c)
			}
		}
	}
}
