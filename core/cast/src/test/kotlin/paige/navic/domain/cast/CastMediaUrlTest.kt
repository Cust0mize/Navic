/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastMediaUrlTest {

	@Test
	fun `the echoed url counts as the same resource`() {
		val url = "http://192.168.3.5:39863/stream?id=7kcsUzfiroJqiVZBigIMR8"
		assertTrue(sameMediaUrl(url, url))
		// renderers may append or re-encode parts of the query
		assertTrue(sameMediaUrl("$url&ext=flac", url))
		assertTrue(
			sameMediaUrl(
				"http://192.168.3.5:39863/stream?bitrate=320&id=7kcsUzfiroJqiVZBigIMR8",
				url
			)
		)
	}

	@Test
	fun `a different song is not the same resource`() {
		assertFalse(
			sameMediaUrl(
				"http://192.168.3.5:39863/stream?id=7kcsUzfiroJqiVZBigIMR8",
				"http://192.168.3.5:39863/stream?id=6vlmIPuDmewxi4PgpZFwbX"
			)
		)
	}

	@Test
	fun `radio urls only match exactly`() {
		val radio = "https://stream.example.net/live.m3u8"
		assertTrue(sameMediaUrl(radio, radio))
		assertFalse(sameMediaUrl("$radio?token=1", radio))
	}

	@Test
	fun `nothing reported is never a match`() {
		assertFalse(sameMediaUrl(null, null))
		assertFalse(sameMediaUrl(null, "http://host/stream?id=a"))
		assertFalse(sameMediaUrl("http://host/stream?id=a", null))
	}
}
