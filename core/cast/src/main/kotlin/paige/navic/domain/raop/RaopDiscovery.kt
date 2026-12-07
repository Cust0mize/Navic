/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import paige.navic.domain.cast.NsdServiceResolver
import java.nio.charset.StandardCharsets

internal class RaopDiscovery(context: Context) {
	private val nsdManager = context.applicationContext.getSystemService(NsdManager::class.java)
	private val receiversByService = mutableMapOf<String, RaopReceiver>()
	private val visibleServices = mutableSetOf<String>()
	private val pendingServices = ArrayDeque<NsdServiceInfo>()
	private var discoveryListener: NsdManager.DiscoveryListener? = null
	private var resolving: Pair<Int, String>? = null
	private var generation = 0

	val receivers: StateFlow<List<RaopReceiver>>
		field = MutableStateFlow(emptyList())

	fun start() {
		if (discoveryListener != null) return
		val currentGeneration = ++generation
		Log.d(TAG, "Starting discovery for $SERVICE_TYPE")

		val listener = object : NsdManager.DiscoveryListener {
			override fun onDiscoveryStarted(serviceType: String) {
				Log.d(TAG, "Discovery started for $serviceType")
			}

			override fun onServiceFound(serviceInfo: NsdServiceInfo) {
				Log.d(TAG, "Found RAOP service ${serviceInfo.serviceName}")
				val serviceName = serviceInfo.serviceName
				if (!visibleServices.add(serviceName)) return
				if (resolving?.second == serviceName) return
				pendingServices.addLast(serviceInfo)
				resolveNext(currentGeneration)
			}

			override fun onServiceLost(serviceInfo: NsdServiceInfo) {
				Log.d(TAG, "RAOP service lost ${serviceInfo.serviceName}")
				val serviceName = serviceInfo.serviceName
				visibleServices.remove(serviceName)
				pendingServices.removeAll { it.serviceName == serviceName }
				if (receiversByService.remove(serviceName) != null) publishReceivers()
			}

			override fun onDiscoveryStopped(serviceType: String) = Unit

			override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
				Log.e(TAG, "RAOP discovery failed ($errorCode)")
				stop()
			}

			override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
				Log.e(TAG, "Stopping RAOP discovery failed ($errorCode)")
				stop()
			}
		}

		discoveryListener = listener
		runCatching {
			nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
		}.onFailure { error ->
			Log.e(TAG, "Could not start RAOP discovery", error)
			stop()
		}
	}

	fun stop() {
		val listener = discoveryListener
		discoveryListener = null
		generation++
		resolving = null
		pendingServices.clear()
		visibleServices.clear()
		if (listener != null) runCatching { nsdManager.stopServiceDiscovery(listener) }
		clearReceivers()
	}

	private fun resolveNext(currentGeneration: Int) {
		if (currentGeneration != generation || resolving != null) return
		val serviceInfo = pendingServices.removeFirstOrNull() ?: return
		val serviceName = serviceInfo.serviceName
		resolving = currentGeneration to serviceName

		try {
			NsdServiceResolver.resolve(
				nsdManager = nsdManager,
				serviceInfo = serviceInfo,
				onFailed = { errorCode ->
					Log.w(TAG, "RAOP resolve failed ($errorCode): $serviceName")
					if (finishResolve(currentGeneration, serviceName)) {
						visibleServices.remove(serviceName)
						resolveNext(currentGeneration)
					}
				},
				onResolved = { resolved ->
					if (finishResolve(currentGeneration, serviceName)) {
						if (serviceName in visibleServices) {
							val properties =
								resolved.attributes.mapKeys { (key, _) -> key.lowercase() }
									.mapValues { (_, value) ->
										String(
											value,
											StandardCharsets.UTF_8
										)
									}
							RaopProtocol.parseReceiver(
								serviceName = resolved.serviceName,
								host = NsdServiceResolver.addressOf(resolved),
								port = resolved.port,
								properties = properties
							)?.let { receiver ->
								Log.i(
									TAG,
									"Resolved RAOP receiver ${receiver.name} at ${receiver.host}:${receiver.port}"
								)
								receiversByService[serviceName] = receiver
								publishReceivers()
							}
						}
						resolveNext(currentGeneration)
					}
				}
			)
		} catch (error: Exception) {
			Log.w(TAG, "Could not resolve RAOP service $serviceName", error)
			if (finishResolve(currentGeneration, serviceName)) {
				visibleServices.remove(serviceName)
				resolveNext(currentGeneration)
			}
		}
	}

	private fun finishResolve(currentGeneration: Int, serviceName: String): Boolean {
		if (resolving != (currentGeneration to serviceName) || currentGeneration != generation) return false
		resolving = null
		return true
	}

	private fun clearReceivers() {
		receiversByService.clear()
		publishReceivers()
	}

	private fun publishReceivers() {
		receivers.value = receiversByService.values.sortedBy { it.name.lowercase() }
	}

	private companion object {
		const val SERVICE_TYPE = "_raop._tcp."
		const val TAG = "RaopDiscovery"
	}
}
