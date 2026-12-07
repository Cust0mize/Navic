/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import paige.navic.domain.cast.CastProbe
import paige.navic.domain.cast.NsdServiceResolver
import java.nio.charset.StandardCharsets

class AirPlayDiscovery(context: Context) : CastProbe {
	private val nsdManager = context.applicationContext.getSystemService(NsdManager::class.java)
	private val receiversByService = mutableMapOf<String, AirPlayReceiver>()
	private val visibleServices = mutableSetOf<String>()
	private val pendingServices = ArrayDeque<NsdServiceInfo>()
	private var discoveryListener: NsdManager.DiscoveryListener? = null
	private var resolving: Pair<Int, String>? = null
	private var generation = 0

	internal val receivers: StateFlow<List<AirPlayReceiver>>
		field = MutableStateFlow(emptyList())

	override fun start() {
		if (discoveryListener != null) return
		val currentGeneration = ++generation
		Log.d(TAG, "Starting discovery for $SERVICE_TYPE")

		val listener = object : NsdManager.DiscoveryListener {
			override fun onDiscoveryStarted(serviceType: String) {
				Log.d(TAG, "Discovery started for $serviceType")
			}

			override fun onServiceFound(serviceInfo: NsdServiceInfo) {
				val serviceName = serviceInfo.serviceName
				if (!visibleServices.add(serviceName)) return
				if (resolving?.second == serviceName) return
				pendingServices.addLast(serviceInfo)
				resolveNext(currentGeneration)
			}

			override fun onServiceLost(serviceInfo: NsdServiceInfo) {
				val serviceName = serviceInfo.serviceName
				visibleServices.remove(serviceName)
				pendingServices.removeAll { it.serviceName == serviceName }
				if (receiversByService.remove(serviceName) != null) publishReceivers()
			}

			override fun onDiscoveryStopped(serviceType: String) = Unit

			override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
				Log.e(TAG, "AirPlay discovery failed ($errorCode)")
				stop()
			}

			override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
				Log.e(TAG, "Stopping AirPlay discovery failed ($errorCode)")
				stop()
			}
		}

		discoveryListener = listener
		runCatching {
			nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
		}.onFailure { error ->
			Log.e(TAG, "Could not start AirPlay discovery", error)
			stop()
		}
	}

	override fun stop() {
		val listener = discoveryListener
		discoveryListener = null
		generation++
		resolving = null
		pendingServices.clear()
		visibleServices.clear()
		if (listener != null) runCatching { nsdManager.stopServiceDiscovery(listener) }
		receiversByService.clear()
		publishReceivers()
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
					Log.w(TAG, "AirPlay resolve failed ($errorCode): $serviceName")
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
							AirPlayProtocol.parseReceiver(
								serviceName = resolved.serviceName,
								host = NsdServiceResolver.addressOf(resolved),
								port = resolved.port,
								properties = properties
							)?.let { receiver ->
								logReceiver(receiver)
								receiversByService[serviceName] = receiver
								publishReceivers()
							}
						}
						resolveNext(currentGeneration)
					}
				}
			)
		} catch (error: Exception) {
			Log.w(TAG, "Could not resolve AirPlay service $serviceName", error)
			if (finishResolve(currentGeneration, serviceName)) {
				visibleServices.remove(serviceName)
				resolveNext(currentGeneration)
			}
		}
	}

	private fun logReceiver(receiver: AirPlayReceiver) {
		Log.i(
			TAG,
			"Resolved ${receiver.name} at ${receiver.host}:${receiver.port} " +
				"model=${receiver.model} srcvers=${receiver.sourceVersion} " +
				"features=0x${receiver.features.toString(16)} " +
				"flags=0x${receiver.statusFlags.toString(16)} audio=${receiver.audioSupport}"
		)
	}

	private fun finishResolve(currentGeneration: Int, serviceName: String): Boolean {
		if (resolving != (currentGeneration to serviceName) || currentGeneration != generation) return false
		resolving = null
		return true
	}

	private fun publishReceivers() {
		receivers.value = receiversByService.values.sortedBy { it.name.lowercase() }
	}

	private companion object {
		const val SERVICE_TYPE = "_airplay._tcp."
		const val TAG = "AirPlayDiscovery"
	}
}
