/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DlnaDescriptionParserTest {
	private val description = """
		<?xml version="1.0"?>
		<root xmlns="urn:schemas-upnp-org:device-1-0">
			<specVersion><major>1</major><minor>0</minor></specVersion>
			<URLBase>http://192.168.1.20:49152/</URLBase>
			<device>
				<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
				<friendlyName>Kitchen Speaker</friendlyName>
				<serviceList>
					<service>
						<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
						<controlURL>/upnp/control/AVTransport1</controlURL>
					</service>
					<service>
						<serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
						<controlURL>/upnp/control/RenderingControl1</controlURL>
					</service>
					<service>
						<serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>
						<controlURL>/upnp/control/ConnectionManager1</controlURL>
					</service>
				</serviceList>
			</device>
		</root>
	""".trimIndent()

	@Test
	fun `parses renderer services against urlbase`() {
		val parsed = DlnaDescriptionParser.parse("http://192.168.1.20:49152/desc.xml", description)

		requireNotNull(parsed)
		assertEquals("Kitchen Speaker", parsed.friendlyName)
		assertEquals(
			"http://192.168.1.20:49152/upnp/control/AVTransport1",
			parsed.avTransport?.controlUrl
		)
		assertEquals(
			"urn:schemas-upnp-org:service:AVTransport:1",
			parsed.avTransport?.type
		)
		assertEquals(
			"http://192.168.1.20:49152/upnp/control/RenderingControl1",
			parsed.renderingControl?.controlUrl
		)
	}

	@Test
	fun `relative urls fall back to the description location`() {
		val xml = description
			.replace(Regex("<URLBase>.*?</URLBase>"), "")
			.replace("/upnp/control/AVTransport1", "control/AVTransport1")

		val parsed = DlnaDescriptionParser.parse("http://192.168.1.20:49152/dmr/desc.xml", xml)

		requireNotNull(parsed)
		assertEquals(
			"http://192.168.1.20:49152/dmr/control/AVTransport1",
			parsed.avTransport?.controlUrl
		)
	}

	@Test
	fun `prefixed tags are read too`() {
		val xml = """
			<?xml version="1.0"?>
			<u:root xmlns:u="urn:schemas-upnp-org:device-1-0">
				<u:device>
					<u:deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</u:deviceType>
					<u:friendlyName>Desk</u:friendlyName>
					<u:serviceList>
						<u:service>
							<u:serviceType>urn:schemas-upnp-org:service:AVTransport:1</u:serviceType>
							<u:controlURL>http://10.0.0.5:1234/avt</u:controlURL>
						</u:service>
					</u:serviceList>
				</u:device>
			</u:root>
		""".trimIndent()

		val parsed = DlnaDescriptionParser.parse("http://10.0.0.5:1234/desc.xml", xml)

		requireNotNull(parsed)
		assertEquals("Desk", parsed.friendlyName)
		assertEquals("http://10.0.0.5:1234/avt", parsed.avTransport?.controlUrl)
		assertNull(parsed.renderingControl)
	}

	@Test
	fun `non renderer devices are ignored`() {
		val xml = description.replace(
			"urn:schemas-upnp-org:device:MediaRenderer:1",
			"urn:schemas-upnp-org:device:MediaServer:1"
		)

		assertNull(DlnaDescriptionParser.parse("http://192.168.1.20:49152/desc.xml", xml))
	}
}
