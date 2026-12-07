/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.cast

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet4Address
import java.util.concurrent.Executor

internal object NsdServiceResolver {
	private val direct = Executor { it.run() }

	fun resolve(
		nsdManager: NsdManager,
		serviceInfo: NsdServiceInfo,
		onResolved: (NsdServiceInfo) -> Unit,
		onFailed: (Int) -> Unit
	) {
		if (Build.VERSION.SDK_INT >= 34) {
			val callback = object : NsdManager.ServiceInfoCallback {
				override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) =
					onFailed(errorCode)

				override fun onServiceInfoCallbackRegistered() = Unit

				override fun onServiceInfoCallbackUnregistered() = Unit

				override fun onServiceLost() = Unit

				override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
					runCatching { nsdManager.unregisterServiceInfoCallback(this) }
					onResolved(serviceInfo)
				}
			}
			nsdManager.registerServiceInfoCallback(serviceInfo, direct, callback)
		} else {
			@Suppress("DEPRECATION")
			nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
				override fun onServiceResolved(resolved: NsdServiceInfo) = onResolved(resolved)

				override fun onResolveFailed(failed: NsdServiceInfo, errorCode: Int) =
					onFailed(errorCode)
			})
		}
	}

	fun addressOf(serviceInfo: NsdServiceInfo): String? =
		if (Build.VERSION.SDK_INT >= 34) {
			val addresses = serviceInfo.hostAddresses
			(addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull())?.hostAddress
		} else {
			@Suppress("DEPRECATION")
			serviceInfo.host?.hostAddress
		}
}
