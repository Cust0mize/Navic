/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.ProxyConfig
import io.ktor.client.engine.http
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.OkHttpClient.Builder
import paige.navic.preferences.AccountSettings
import paige.navic.preferences.PreferenceManager
import java.security.SecureRandom
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager

val PROXY_URL_REGEX = Regex("(socks[4-5]?|https?)?://(.+):?(\\d+)")

fun String.getProxyUrlOrNull(): String? {
	return this.trim().takeIf { PROXY_URL_REGEX.matches(it) }
}

fun createSSLSocketFactory(trustManagers: Array<TrustManager>): SSLSocketFactory? {
	return SSLContext.getInstance("SSL").also {
		it.init(null, trustManagers, SecureRandom())
	}.socketFactory
}

fun buildKtorEngine(
	okHttpClient: OkHttpClient
): HttpClientEngine {
	return OkHttp.create {
		preconfigured = okHttpClient
	}
}

fun buildKtorClient(
	okHttpClient: OkHttpClient
): HttpClient {
	return HttpClient(OkHttp) {
		engine {
			preconfigured = okHttpClient
		}
	}
}

// media3's ktor data source is bugged
fun createOkHttpClient(
	proxyUrl: String? = null,
	trustAllCerts: Boolean = false,
	cronetInterceptor: Interceptor? = null,
	extraInterceptors: List<Interceptor>? = null,
	enableCronet: Boolean = false,
	dnsResolver: Dns? = null,
	customHeaders: Map<String, String>? = null
): OkHttpClient {
	return Builder().apply {
		proxyUrl?.let {
			proxy(extractProxyConfigFromUrl(it))
		}

		if (trustAllCerts) {
			val noopTrustManager = NoopTrustManager()
			createSSLSocketFactory(
				arrayOf(noopTrustManager)
			)?.let {
				sslSocketFactory(it, noopTrustManager)
			}
		}

		dnsResolver?.let {
			dns(it)
			if (it is NavicAddressHelper) {
				addInterceptor(it.requestInterceptor)
			}
		}

		if (extraInterceptors != null) {
			for (interceptor in extraInterceptors) {
				interceptor.let(this::addInterceptor)
			}
		}

		if (!customHeaders.isNullOrEmpty()) {
			this.addInterceptor {
				val request = it.request()
					.newBuilder()
					.apply {
						customHeaders.forEach(::header)
					}.build()

				it.proceed(request)
			}
		}

		// according to google, this should be the last thing in the interceptors
		if (enableCronet) {
			cronetInterceptor?.let(this::addInterceptor)
		}
	}.build()
}

fun createHttpClient(
	trustAllCerts: Boolean = false,
	customHeaders: Map<String, String>? = null,
	cronetInterceptor: Interceptor?,
	enableCronet: Boolean = false,
	proxyUrl: String? = null,
	dnsResolver: Dns? = null
): HttpClient {
	val engine = buildKtorEngine(
		createOkHttpClient(
			proxyUrl = proxyUrl,
			trustAllCerts = trustAllCerts,
			cronetInterceptor = cronetInterceptor,
			enableCronet = enableCronet,
			dnsResolver = dnsResolver,
			customHeaders = customHeaders
		)
	)
	val block: HttpClientConfig<*>.() -> Unit = {
		if (customHeaders?.isNotEmpty() == true) {
			defaultRequest {
				customHeaders.forEach { (key, value) -> header(key, value) }
			}
		}
	}

	return HttpClient(engine, block)
}

fun extractProxyConfigFromUrl(url: String): ProxyConfig? {
	if (url.startsWith("http")) {
		return ProxyBuilder.http(url)
	} else if (url.startsWith("socks")) {
		val match = PROXY_URL_REGEX.matchEntire(url)

		if (match?.groupValues?.isNotEmpty() == true) {
			val port = match.groupValues.getOrNull(1)?.toIntOrNull()

			return ProxyBuilder.socks(
				match.groupValues[0],
				port ?: 1080
			)
		}
	}
	return null
}

fun createHttpClientWithPreferences(
	preferenceManager: PreferenceManager,
	accountSettings: AccountSettings,
	dnsResolver: NavicAddressHelper,
	cronetInterceptor: Interceptor?
): HttpClient {
	return createHttpClient(
		trustAllCerts = preferenceManager.dangerousSslNoopEnabled,
		customHeaders = accountSettings.customHeadersMap(),
		cronetInterceptor = cronetInterceptor,
		enableCronet = preferenceManager.cronetEnabled,
		proxyUrl = preferenceManager.proxyUrl,
		dnsResolver = dnsResolver
	)
}
