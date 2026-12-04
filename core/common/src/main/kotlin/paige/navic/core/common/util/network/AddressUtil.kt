/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.core.common.util.network

import androidx.core.net.toUri
import java.net.InetAddress

object AddressUtil {
	fun isAddressLocal(address: String): Boolean {
		return InetAddress.getByName(address).isLinkLocalAddress
	}

	fun extractHostFromUri(uri: String): String? {
		return uri.toUri().host
	}
}
