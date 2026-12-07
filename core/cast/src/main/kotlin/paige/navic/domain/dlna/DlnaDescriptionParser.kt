/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.dlna

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.URI

internal data class DlnaService(val type: String, val controlUrl: String)

internal data class DlnaDescription(
	val friendlyName: String?,
	val avTransport: DlnaService?,
	val renderingControl: DlnaService?
)

// plain jvm code so the upnp description handling can be unit tested
internal object DlnaDescriptionParser {
	fun parse(location: String, xml: String): DlnaDescription? {
		val parser = XmlPullParserFactory.newInstance().newPullParser()
		parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
		parser.setInput(StringReader(xml))

		var friendlyName: String? = null
		var urlBase: String? = null
		var isRenderer = false
		var avTransport: DlnaService? = null
		var renderingControl: DlnaService? = null

		var event = parser.eventType
		while (event != XmlPullParser.END_DOCUMENT) {
			if (event == XmlPullParser.START_TAG) {
				when (parser.name.substringAfter(':')) {
					"URLBase" -> urlBase = parser.nextText().trim()
					"friendlyName" -> if (friendlyName == null) {
						friendlyName = parser.nextText().trim()
					}

					"deviceType" -> {
						if (parser.nextText().trim().contains("MediaRenderer")) isRenderer = true
					}

					"service" -> {
						val service = readService(parser)
						if (service != null) {
							when {
								service.type.contains("AVTransport") -> avTransport = service
								service.type.contains("RenderingControl") -> renderingControl =
									service
							}
						}
					}
				}
			}
			event = parser.next()
		}

		if (!isRenderer) return null
		// urlbase is optional and relative to the description url when absent
		val base = urlBase?.takeIf { it.isNotEmpty() } ?: location
		return DlnaDescription(
			friendlyName = friendlyName,
			avTransport = avTransport?.resolve(base),
			renderingControl = renderingControl?.resolve(base)
		)
	}

	private fun readService(parser: XmlPullParser): DlnaService? {
		var type: String? = null
		var controlUrl: String? = null
		val serviceDepth = parser.depth

		var event = parser.next()
		while (!(event == XmlPullParser.END_TAG && parser.depth == serviceDepth)) {
			if (event == XmlPullParser.START_TAG) {
				when (parser.name.substringAfter(':')) {
					"serviceType" -> type = parser.nextText().trim()
					"controlURL" -> controlUrl = parser.nextText().trim()
				}
			}
			event = parser.next()
		}
		return if (type != null && controlUrl != null) DlnaService(type, controlUrl) else null
	}

	private fun DlnaService.resolve(base: String): DlnaService =
		copy(controlUrl = resolveUrl(base, controlUrl) ?: controlUrl)

	private fun resolveUrl(base: String, url: String): String =
		runCatching { URI(base).resolve(url).toString() }.getOrDefault(url)
}
