/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.extractor.metadata.icy.IcyHeaders
import com.russhwolf.settings.SharedPreferencesSettings
import io.ktor.client.HttpClient
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.OkHttpClient.Builder
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import paige.navic.R
import paige.navic.core.common.util.network.NoopTrustManager
import paige.navic.discord.CoverArtUploadManager
import paige.navic.domain.airplay.AirPlay2Manager
import paige.navic.domain.cast.CastController
import paige.navic.domain.cast.LocalMediaServer
import paige.navic.domain.dlna.DlnaManager
import paige.navic.domain.download.DownloadProcessor
import paige.navic.domain.fcast.FCastManager
import paige.navic.domain.metadata.artist.ArtistMetadataService
import paige.navic.domain.manager.playback.AudioGainManager
import paige.navic.domain.manager.playback.EqualizerManager
import paige.navic.domain.manager.playback.SleepTimerManager
import paige.navic.domain.manager.runtime.NotificationManager
import paige.navic.domain.manager.runtime.PermissionManager
import paige.navic.domain.manager.runtime.ShortcutManager
import paige.navic.domain.manager.runtime.StorageManager
import paige.navic.domain.manager.session.DownloadManager
import paige.navic.domain.manager.session.DownloadState
import paige.navic.domain.manager.session.LoginManager
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SyncManager
import paige.navic.domain.manager.session.account.AccountStore
import paige.navic.domain.manager.session.connectivity.ConnectivityManager
import paige.navic.domain.manager.session.connectivity.ReachabilityFlow
import paige.navic.domain.manager.ui.AppIconManager
import paige.navic.domain.manager.ui.LinkManager
import paige.navic.domain.manager.ui.LogManager
import paige.navic.domain.manager.ui.ShareManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.media.CoverArtCache
import paige.navic.domain.raop.RaopManager
import paige.navic.domain.server.MultipleMusicProviderFactory
import paige.navic.domain.server.MusicProviderFactory
import paige.navic.domain.server.RemoteMusicServerFactory
import paige.navic.domain.server.jellyfin.JellyfinMusicServerFactory
import paige.navic.domain.server.local.LocalMusicLibraryFactory
import paige.navic.domain.server.local.NavicM3uPlaylistPersistence
import paige.navic.domain.server.navidrome.NavidromeMusicServerFactory
import paige.navic.domain.server.subsonic.SubsonicMusicServerFactory
import paige.navic.domain.sync.SyncActionProcessor
import paige.navic.domain.sync.SyncActionQueue
import paige.navic.domain.sync.SyncCoordinator
import paige.navic.playback.PlaybackNotifier
import paige.navic.playback.PlaybackThread
import paige.navic.playback.exoplayer.ExoStateHolder
import paige.navic.playback.exoplayer.PlayerCustomLayoutLabels
import paige.navic.playback.exoplayer.impl.cache.NavicDataSource.NavicDataSourceFactory
import paige.navic.playback.exoplayer.impl.cache.StreamCacheManager
import paige.navic.playback.exoplayer.impl.library.AndroidAutoLibrary
import paige.navic.playback.exoplayer.impl.library.MediaLibraryBrowser
import paige.navic.playback.exoplayer.impl.listeners.DiscordIntegrationFactory
import paige.navic.playback.exoplayer.impl.listeners.ExoDiscordIntegrationImpl
import paige.navic.preferences.AccountSettings
import paige.navic.preferences.PreferenceManager
import paige.navic.util.network.CronetSupport
import paige.navic.util.network.CronetSupportImpl
import paige.navic.util.network.NavicAddressHelper
import paige.navic.util.network.buildKtorClient
import paige.navic.util.network.createSSLSocketFactory
import paige.navic.util.network.extractProxyConfigFromUrl
import paige.navic.util.network.getProxyUrlOrNull
import paige.navic.util.preferencesFile
import java.util.concurrent.TimeUnit

val managerModule = module {
	single {
		val context = androidApplication()
		AccountStore(
			SharedPreferencesSettings(
				context.getSharedPreferences(
					preferencesFile(context),
					Context.MODE_PRIVATE
				),
				commit = true
			)
		)
	}
	single<CronetSupport> { CronetSupportImpl() }
	single<OkHttpClient> {
		Builder().apply {
			// cold servers regularly take >10s to answer the first auth request
			connectTimeout(30, TimeUnit.SECONDS)
			readTimeout(30, TimeUnit.SECONDS)
			val preferenceManager: PreferenceManager = get()
			val accountSettings: AccountSettings = get()
			val proxyUrl = preferenceManager.proxyUrl.getProxyUrlOrNull()
			val trustAllCerts = preferenceManager.dangerousSslNoopEnabled
			val dnsResolver: NavicAddressHelper = get()
			val customHeaders = accountSettings.customHeadersMap()
			val enableCronet = preferenceManager.cronetEnabled
			val cronetInterceptor: Interceptor? =
				get<CronetSupport>().createInterceptor(androidApplication())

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

			dnsResolver.let {
				dns(it)
				addInterceptor(it.requestInterceptor)
			}

			connectionPool(
				ConnectionPool(
					maxIdleConnections = 20,
					keepAliveDuration = 5,
					timeUnit = TimeUnit.MINUTES
				)
			)

			if (customHeaders.isNotEmpty()) {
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
	single<HttpClient> { buildKtorClient(get()) }

	single { AccountSettings(get(), get<AccountStore>().keyPrefix) }
	singleOf(::AppIconManager)
	singleOf(::ArtistMetadataService)
	singleOf(::AudioGainManager)
	singleOf(::ConnectivityManager)
	singleOf(::CoverArtCache)
	singleOf(::CoverArtUploadManager)
	singleOf(::DownloadManager)
	single<DownloadState> { get<DownloadManager>() }
	singleOf(::DownloadProcessor)
	singleOf(::EqualizerManager)
	singleOf(::FCastManager)
	singleOf(::DlnaManager)
	singleOf(::RaopManager)
	singleOf(::AirPlay2Manager)
	single {
		CastController(
			managers = listOf(
				get<FCastManager>(),
				get<DlnaManager>(),
				get<RaopManager>(),
				get<AirPlay2Manager>()
			)
		)
	}
	singleOf(::LocalMediaServer)
	singleOf(::LinkManager)
	singleOf(::LogManager)
	singleOf(::LoginManager)
	singleOf(::NotificationManager)
	singleOf(::PermissionManager)
	singleOf(::ShortcutManager)
	singleOf(::PreferenceManager)
	singleOf(::ReachabilityFlow)
	singleOf(::SessionManager)
	singleOf(::ShareManager)
	singleOf(::SleepTimerManager)
	singleOf(::SnackBarManager)
	singleOf(::StorageManager)
	singleOf(::NavicM3uPlaylistPersistence)
	singleOf(::StreamCacheManager)
	singleOf(::JellyfinMusicServerFactory)
	singleOf(::NavidromeMusicServerFactory)
	singleOf(::SubsonicMusicServerFactory)
	singleOf(::LocalMusicLibraryFactory)
	single {
		MultipleMusicProviderFactory(
			navidromeFactory = get(),
			subsonicFactory = get(),
			jellyfinFactory = get(),
			localFactory = get()
		)
	}
	single<MusicProviderFactory> { get<MultipleMusicProviderFactory>() }
	single<RemoteMusicServerFactory> { get<MultipleMusicProviderFactory>() }
	singleOf(::SyncActionProcessor)
	singleOf(::SyncCoordinator)
	single(createdAtStart = true) {
		SyncManager(
			context = get(),
			syncDao = get(),
			albumDao = get(),
			pendingScrobbleDao = get(),
			sessionManager = get(),
			accountSettings = get()
		)
	}
	single<SyncActionQueue> { get<SyncManager>() }
	single<() -> DataSource.Factory> {
		@OptIn(UnstableApi::class)
		val provider: () -> DataSource.Factory = {
			// TODO: figure out why KtorDataSource causes #650
			OkHttpDataSource.Factory(
				get<OkHttpClient>()
			).setDefaultRequestProperties(
				mapOf(
					IcyHeaders.REQUEST_HEADER_ENABLE_METADATA_NAME to
						IcyHeaders.REQUEST_HEADER_ENABLE_METADATA_VALUE
				)
			)
		}
		provider
	}
	single {
		NavicDataSourceFactory(
			context = androidApplication(),
			downloadManager = get(),
			sessionManager = get(),
			streamCacheManager = get(),
			preferenceManager = get(),
			connectivityManager = get(),
			upstreamFactoryProvider = get()
		)
	}
	singleOf(::AndroidAutoLibrary)
	single<MediaLibraryBrowser> { get<AndroidAutoLibrary>() }
	single<DiscordIntegrationFactory> {
		DiscordIntegrationFactory { player -> ExoDiscordIntegrationImpl(player) }
	}
	single<PlaybackNotifier> {
		val snackBarManager = get<SnackBarManager>()
		object : PlaybackNotifier {
			override fun addedToQueue() = snackBarManager.notifyAddedToQueue()
			override fun playNext() = snackBarManager.notifyPlayNext()
			override fun queueCleared(onUndo: () -> Unit) = snackBarManager.notifyWithAction(
				resource = R.string.notice_cleared_queue,
				actionLabelRes = R.string.action_undo,
				onAction = { onUndo() }
			)
			override fun instantMixFailed() = snackBarManager.notify(R.string.notice_instant_mix_failed)
			override fun instantMixEmpty() = snackBarManager.notify(R.string.notice_instant_mix_empty)
		}
	}
	single {
		PlayerCustomLayoutLabels(
			shuffle = get<Context>().getString(R.string.action_shuffle),
			repeat = get<Context>().getString(R.string.action_repeat)
		)
	}
	singleOf(::PlaybackThread)
	singleOf(::ExoStateHolder)
}
