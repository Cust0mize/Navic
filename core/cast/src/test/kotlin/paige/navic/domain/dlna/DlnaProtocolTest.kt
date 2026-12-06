/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaProtocolTest {
	@Test
	fun `soap envelope targets action and escapes args`() {
		val xml = DlnaProtocol.soapEnvelope(
			serviceType = "urn:schemas-upnp-org:service:AVTransport:1",
			action = "SetAVTransportURI",
			args = mapOf(
				"InstanceID" to "0",
				"CurrentURI" to "http://host/a?b=1&c=<x>"
			)
		)

		assertTrue(
			xml.contains(
				"<u:SetAVTransportURI " +
					"xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">"
			)
		)
		assertTrue(xml.contains("<CurrentURI>http://host/a?b=1&amp;c=&lt;x&gt;</CurrentURI>"))
		assertTrue(xml.contains("</u:SetAVTransportURI>"))
		assertEquals(
			"\"urn:schemas-upnp-org:service:AVTransport:1#Play\"",
			DlnaProtocol.soapAction("urn:schemas-upnp-org:service:AVTransport:1", "Play")
		)
	}

	@Test
	fun `didl metadata escapes title and carries the resource`() {
		val xml = DlnaProtocol.didlMetadata(
			title = "A & B <c>",
			artist = "Artist & Co",
			album = "Album <1>",
			url = "http://192.168.1.2:8000/stream?id=1",
			mimeType = "audio/flac",
			coverUrl = "http://192.168.1.2:8000/cover?id=1"
		)

		assertTrue(xml.contains("<dc:title>A &amp; B &lt;c&gt;</dc:title>"))
		assertTrue(xml.contains("<dc:creator>Artist &amp; Co</dc:creator>"))
		assertTrue(xml.contains("<upnp:artist>Artist &amp; Co</upnp:artist>"))
		assertTrue(xml.contains("<upnp:album>Album &lt;1&gt;</upnp:album>"))
		assertTrue(xml.contains("protocolInfo=\"http-get:*:audio/flac:DLNA.ORG_OP=01;"))
		assertTrue(xml.contains("DLNA.ORG_CI=0;"))
		assertTrue(xml.contains("<upnp:albumArtURI dlna:profileID=\"JPEG_TN\">"))
		assertTrue(xml.contains("http://192.168.1.2:8000/stream?id=1"))
	}

	@Test
	fun `unknown metadata omits empty tags`() {
		val xml = DlnaProtocol.didlMetadata(
			title = "Song",
			artist = null,
			album = "  ",
			url = "http://192.168.1.2:8000/stream?id=1",
			mimeType = "audio/mpeg",
			coverUrl = null
		)

		assertTrue(xml.contains("<dc:title>Song</dc:title>"))
		assertTrue(!xml.contains("upnp:artist"))
		assertTrue(!xml.contains("upnp:album>"))
		assertTrue(!xml.contains("albumArtURI"))
	}

	@Test
	fun `time formatting and parsing roundtrip`() {
		assertEquals("01:02:03", DlnaProtocol.formatTime(3723.9))
		assertEquals(3723.0, DlnaProtocol.parseTime("1:02:03")!!, 0.001)
		assertEquals(3723.0, DlnaProtocol.parseTime("01:02:03")!!, 0.001)
		assertEquals(83.0, DlnaProtocol.parseTime("0:01:23")!!, 0.001)
		assertEquals(83.5, DlnaProtocol.parseTime("0:01:23.500")!!, 0.001)
		assertNull(DlnaProtocol.parseTime("NOT_IMPLEMENTED"))
		assertNull(DlnaProtocol.parseTime(null))
	}

	@Test
	fun `soap response values are extracted`() {
		val values = DlnaProtocol.parseSoapValues(
			"""
			<?xml version="1.0"?>
			<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
				<s:Body>
					<u:GetTransportInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
						<CurrentTransportState>PLAYING</CurrentTransportState>
						<CurrentTransportStatus>OK</CurrentTransportStatus>
						<CurrentSpeed>1</CurrentSpeed>
					</u:GetTransportInfoResponse>
				</s:Body>
			</s:Envelope>
			""".trimIndent()
		)

		assertEquals("PLAYING", values["CurrentTransportState"])
		assertEquals("OK", values["CurrentTransportStatus"])
		assertEquals("1", values["CurrentSpeed"])
	}

	@Test
	fun `soap position info is extracted`() {
		val values = DlnaProtocol.parseSoapValues(
			"""
			<?xml version="1.0"?>
			<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
				<s:Body>
					<u:GetPositionInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
						<Track>1</Track>
						<TrackDuration>00:03:25</TrackDuration>
						<TrackURI>http://192.168.1.20:8080/stream/id=1</TrackURI>
						<RelTime>00:01:02</RelTime>
						<AbsTime>00:01:02</AbsTime>
					</u:GetPositionInfoResponse>
				</s:Body>
			</s:Envelope>
			""".trimIndent()
		)

		assertEquals(205.0, DlnaProtocol.parseTime(values["TrackDuration"])!!, 0.001)
		assertEquals(62.0, DlnaProtocol.parseTime(values["RelTime"])!!, 0.001)
	}

	@Test
	fun `track completion needs playback to reach the end`() {
		assertTrue(
			DlnaProtocol.trackCompleted("PLAYING", "STOPPED", 179.5, 180.0)
		)
		assertTrue(
			DlnaProtocol.trackCompleted("TRANSITIONING", "NO_MEDIA_PRESENT", 61.0, 62.0)
		)
		// stopped early by the user, not finished
		assertTrue(!DlnaProtocol.trackCompleted("PLAYING", "STOPPED", 30.0, 180.0))
		// an already stopped instance can't complete twice
		assertTrue(!DlnaProtocol.trackCompleted("STOPPED", "STOPPED", 180.0, 180.0))
		// paused then stopped is not a natural end
		assertTrue(!DlnaProtocol.trackCompleted("PAUSED_PLAYBACK", "STOPPED", 180.0, 180.0))
		// without a duration there is no proof
		assertTrue(!DlnaProtocol.trackCompleted("PLAYING", "STOPPED", 180.0, null))
		assertTrue(!DlnaProtocol.trackCompleted(null, "STOPPED", 180.0, 180.0))
	}

	@Test
	fun `a fresh poll does not undo a seek`() {
		// renderer still reports the pre-seek position 1s later
		assertTrue(
			!DlnaProtocol.polledPositionIsSettled(
				pendingTarget = 120.0,
				pendingAtMs = 1_000,
				nowMs = 2_000,
				polledSeconds = 12.0,
				terminal = false
			)
		)
		// the renderer caught up
		assertTrue(
			DlnaProtocol.polledPositionIsSettled(
				pendingTarget = 120.0,
				pendingAtMs = 1_000,
				nowMs = 2_000,
				polledSeconds = 121.5,
				terminal = false
			)
		)
		// stop wins outright
		assertTrue(
			DlnaProtocol.polledPositionIsSettled(
				pendingTarget = 120.0,
				pendingAtMs = 1_000,
				nowMs = 1_500,
				polledSeconds = 0.0,
				terminal = true
			)
		)
		// a seek the renderer silently ignored must not stick forever
		assertTrue(
			DlnaProtocol.polledPositionIsSettled(
				pendingTarget = 120.0,
				pendingAtMs = 1_000,
				nowMs = 6_000,
				polledSeconds = 12.0,
				terminal = false
			)
		)
	}

	@Test
	fun `ssdp headers are lowercased and trimmed`() {
		val headers = DlnaProtocol.parseSsdpHeaders(
			"HTTP/1.1 200 OK\r\n" +
				"LOCATION: http://192.168.1.9:9197/dmr\r\n" +
				"USN: uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
				"SERVER: Linux/6 UPnP/1.0\r\n"
		)

		assertEquals("http://192.168.1.9:9197/dmr", headers["location"])
		assertEquals(
			"uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1",
			headers["usn"]
		)
	}
}
