/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic

import android.annotation.SuppressLint
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.EaseOutQuart
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.unveilIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy.Companion.detailPane
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy.Companion.listPane
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplay.popTransitionSpec
import androidx.navigation3.ui.NavDisplay.predictivePopTransitionSpec
import androidx.navigation3.ui.NavDisplay.transitionSpec
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.koin.compose.koinInject
import paige.navic.designsystem.theme.AdaptiveAnimatedVisibility
import paige.navic.designsystem.theme.NavicTheme
import paige.navic.di.LocalBottomBarHeight
import paige.navic.di.LocalBottomBarScrollManager
import paige.navic.di.LocalNavStack
import paige.navic.di.LocalSharedTransitionScope
import paige.navic.di.LocalSizeClass
import paige.navic.di.LocalSnackBarState
import paige.navic.domain.manager.session.SessionManager
import paige.navic.domain.manager.session.SessionState
import paige.navic.domain.manager.ui.BottomBarScrollManager
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.settings.BottomBarVisibilityMode
import paige.navic.domain.model.settings.ExplicitContentPlayback
import paige.navic.domain.model.settings.PerformanceMode
import paige.navic.domain.model.snackbars.SnackBarEvent
import paige.navic.domain.server.ServerCommand
import paige.navic.performance.PerformanceMonitor
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.ErrorCodeBlock
import paige.navic.ui.component.dialog.AlertDialog
import paige.navic.ui.component.layout.RootBottomBar
import paige.navic.ui.component.layout.SideBar
import paige.navic.ui.component.snackbar.NavicSnackBar
import paige.navic.ui.component.snackbar.SwipeableSnackBarHost
import paige.navic.ui.navigation.BottomSheetSceneStrategy
import paige.navic.ui.navigation.NowPlayingSceneStrategy
import paige.navic.ui.navigation.Screen
import paige.navic.ui.navigation.showsRootBottomBar
import paige.navic.ui.screen.album.AlbumListScreen
import paige.navic.ui.screen.artist.ArtistDetailScreen
import paige.navic.ui.screen.artist.ArtistListScreen
import paige.navic.ui.screen.chat.ChatScreen
import paige.navic.ui.screen.collection.CollectionDetailScreen
import paige.navic.ui.screen.genre.GenreDetailScreen
import paige.navic.ui.screen.genre.GenreListScreen
import paige.navic.ui.screen.imageView.ImageViewScreen
import paige.navic.ui.screen.library.LibraryScreen
import paige.navic.ui.screen.login.LoginScreen
import paige.navic.ui.screen.lyrics.LyricsScreen
import paige.navic.ui.screen.nowPlaying.NowPlayingScreen
import paige.navic.ui.screen.nowPlaying.PlaybackSpeedScreen
import paige.navic.ui.screen.playlist.PlaylistListScreen
import paige.navic.ui.screen.queue.QueueScreen
import paige.navic.ui.screen.radio.RadioListScreen
import paige.navic.ui.screen.search.SearchScreen
import paige.navic.ui.screen.settings.AudioEffectsScreen
import paige.navic.ui.screen.settings.BottomBarScreen
import paige.navic.ui.screen.settings.FontsScreen
import paige.navic.ui.screen.settings.SettingsAboutScreen
import paige.navic.ui.screen.settings.SettingsAlternativeAddressesScreen
import paige.navic.ui.screen.settings.SettingsAppIconScreen
import paige.navic.ui.screen.settings.SettingsAppearanceScreen
import paige.navic.ui.screen.settings.SettingsConnectionOptionsScreen
import paige.navic.ui.screen.settings.SettingsCustomHeadersScreen
import paige.navic.ui.screen.settings.SettingsDataStorageScreen
import paige.navic.ui.screen.settings.SettingsDeveloperScreen
import paige.navic.ui.screen.settings.SettingsDownloadQualityScreen
import paige.navic.ui.screen.settings.SettingsEqualizerScreen
import paige.navic.ui.screen.settings.SettingsLocalLibraryScreen
import paige.navic.ui.screen.settings.SettingsLogsScreen
import paige.navic.ui.screen.settings.SettingsNowPlayingScreen
import paige.navic.ui.screen.settings.SettingsPlaybackScreen
import paige.navic.ui.screen.settings.SettingsScreen
import paige.navic.ui.screen.settings.SettingsStreamingQualityScreen
import paige.navic.ui.screen.settings.SettingsThemesScreen
import paige.navic.ui.screen.share.ShareListScreen
import paige.navic.ui.screen.song.SongDetailScreen
import paige.navic.ui.screen.song.SongDetailSheet
import paige.navic.ui.screen.song.SongListScreen
import paige.navic.ui.screen.starred.StarredScreen
import paige.navic.ui.screen.stats.StatisticsScreen
import paige.navic.ui.util.Material3Transitions
import paige.navic.update.UpdateSupport

@OptIn(ExperimentalSerializationApi::class)
private val config = SavedStateConfiguration {
	serializersModule = SerializersModule {
		polymorphic(NavKey::class) {
			subclassesOfSealed<Screen>()
		}
	}
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
fun App() {
	val density = LocalDensity.current
	val activity = LocalActivity.current!!
	val resources = LocalResources.current
	val context = koinInject<Context>()

	val sizeClass = calculateWindowSizeClass(activity)
	val sessionManager = koinInject<SessionManager>()
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<PlayerRepository>()
	val performanceMonitor = koinInject<PerformanceMonitor>()
	val automaticPerformanceMode by performanceMonitor.mode.collectAsStateWithLifecycle()
	val performanceMode =
		remember(automaticPerformanceMode, preferenceManager.animationPerformance) {
			preferenceManager.animationPerformance.resolve(automaticPerformanceMode)
		}

	val sessionState by sessionManager.sessionState.collectAsStateWithLifecycle()
	val backStack = rememberNavBackStack(
		config, if (sessionState is SessionState.Unauthenticated) {
			Screen.Login()
		} else {
			Screen.Library()
		}
	)

	LaunchedEffect(sessionState) {
		when (sessionState) {
			is SessionState.Unauthenticated if backStack.lastOrNull() != Screen.Login -> {
				backStack.clear()
				backStack.add(Screen.Login())
			}

			is SessionState.Authenticated if backStack.lastOrNull() == Screen.Login -> {
				backStack.clear()
				backStack.add(Screen.Library())
			}

			is SessionState.Restoring if backStack.lastOrNull() == Screen.Login -> {
				backStack.clear()
				backStack.add(Screen.Library())
			}
			else -> {}
		}
	}

	val snackBarState = remember { SnackbarHostState() }
	val snackBarManager = koinInject<SnackBarManager>()
	var errorToShow by remember { mutableStateOf<Exception?>(null) }

	LaunchedEffect(Unit) {
		snackBarManager.events.collectLatest { event ->
			if (event is SnackBarEvent.Actionable) {
				val actionLabelRes = event.actionLabelRes
				val actionLabel = actionLabelRes?.let { resources.getString(it) }
				val duration = if (actionLabelRes != null) {
					SnackbarDuration.Long
				} else {
					SnackbarDuration.Short
				}

				val result = snackBarState.showSnackbar(
					message = resources.getString(event.resource, *event.args.toTypedArray()),
					actionLabel = actionLabel,
					duration = duration
				)
				if (result == SnackbarResult.ActionPerformed) {
					event.onAction?.invoke(context)
				}
			} else {
				if (event !is SnackBarEvent.Error) return@collectLatest

				val result = snackBarState.showSnackbar(
					message = resources.getString(R.string.info_error),
					actionLabel = resources.getString(R.string.info_error_show),
					duration = SnackbarDuration.Long
				)
				if (result == SnackbarResult.ActionPerformed) {
					errorToShow = event.exception
				}
			}
		}
	}

	val scrollManager = remember {
		BottomBarScrollManager(with(density) { 50.dp.toPx() })
	}

	var appStarted by rememberSaveable { mutableStateOf(false) }

	LaunchedEffect(Unit) {
		if (!appStarted) {
			appStarted = true
			if (preferenceManager.explicitContentPlayback == ExplicitContentPlayback.SkipForThisSession) {
				preferenceManager.explicitContentPlayback = ExplicitContentPlayback.Allowed
			}
		}
	}

	// there's probably a better place to put this
	LaunchedEffect(sessionManager.commandFlow) {
		sessionManager.commandFlow?.commands?.collectLatest { command ->
			when (command) {
				is ServerCommand.DisplayMessage -> snackBarState.showSnackbar(
					message = "Message from server: ${command.message}"
				)
				is ServerCommand.PlaybackCommand.Stop,
				is ServerCommand.PlaybackCommand.Pause -> player.pause()

				is ServerCommand.PlaybackCommand.Resume -> player.resume()
				is ServerCommand.PlaybackCommand.Toggle -> player.togglePlay()
				is ServerCommand.PlaybackCommand.PreviousTrack -> player.previous()
				is ServerCommand.PlaybackCommand.NextTrack -> player.next()
				is ServerCommand.PlaybackCommand.Seek -> player.seek(command.positionMs)
			}
		}
	}

	var bottomBarHeight by remember { mutableStateOf(0.dp) }
	var nowPlayingExpanded by remember { mutableStateOf(false) }
	val showBottomBar by remember(backStack, sizeClass, nowPlayingExpanded) {
		derivedStateOf {
			val allScreens = preferenceManager.bottomBarVisibilityMode == BottomBarVisibilityMode.AllScreens
			val nowPlayingIndex = backStack.indexOfLast { it == Screen.NowPlaying }
			val shouldShow = if (nowPlayingIndex >= 0 && !nowPlayingExpanded) {
				backStack.getOrNull(nowPlayingIndex - 1).showsRootBottomBar(allScreens)
			} else {
				backStack.lastOrNull().showsRootBottomBar(allScreens)
			}
			sizeClass.widthSizeClass < WindowWidthSizeClass.Medium && shouldShow
		}
	}

	SharedTransitionLayout {
		CompositionLocalProvider(
			LocalNavStack provides backStack,
			LocalSnackBarState provides snackBarState,
			LocalSharedTransitionScope provides this@SharedTransitionLayout,
			LocalBottomBarScrollManager provides scrollManager,
			LocalBottomBarHeight provides if (showBottomBar) bottomBarHeight else 0.dp,
			LocalSizeClass provides sizeClass
		) {
			NavicTheme(performanceMode = performanceMode) {
				errorToShow?.let { error ->
					AlertDialog(
						onDismissRequest = { errorToShow = null },
						title = { Text(resources.getString(R.string.info_error)) },
						text = { ErrorCodeBlock(error) },
						confirmButton = {
							TextButton(onClick = { errorToShow = null }) {
								Text(resources.getString(R.string.action_ok))
							}
						}
					)
				}
				Row(modifier = Modifier.fillMaxSize()) rowScope@ {
					if (sizeClass.widthSizeClass >= WindowWidthSizeClass.Medium
						&& !backStack.any { it is Screen.Login }
					) {
						SideBar()
					}
					@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
					Scaffold(
						modifier = Modifier.nestedScroll(scrollManager.connection),
						snackbarHost = {
							SwipeableSnackBarHost(hostState = snackBarState) { snackBarData, offset ->
								NavicSnackBar(
									snackBarData = snackBarData,
									modifier = Modifier.offset(x = offset)
								)
							}
						}
					) { _ ->
						Box(modifier = Modifier.fillMaxSize()) {
							NavDisplay(
								modifier = Modifier
									.fillMaxSize()
									.consumeWindowInsets(
										WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
									),
								backStack = backStack,
								sceneStrategies = listOf(
									remember { NowPlayingSceneStrategy { nowPlayingExpanded = it } },
									remember { BottomSheetSceneStrategy() },
									rememberListDetailSceneStrategy()
								),
								entryDecorators = listOf(
									rememberSaveableStateHolderNavEntryDecorator(),

									// makes it so that ViewModels get destroyed if their
									// associated screen is removed from the back stack
									//
									// this might not always be desirable, so the
									// `PersistentViewModelStoreOwner` class is used for
									// certain ViewModels to work around this
									rememberViewModelStoreNavEntryDecorator()
								),
								onBack = {
									if (backStack.size >= 2) {
										backStack.removeLastOrNull()
									}
								},
								entryProvider = entryProvider(backStack, performanceMode),
								sharedTransitionScope = this@SharedTransitionLayout,
								transitionSpec = {
									navEnter(performanceMode, density) togetherWith
										navExit(performanceMode, density)
								},
								popTransitionSpec = {
									navPopEnter(performanceMode, density) togetherWith
										navPopExit(performanceMode, density)
								},
								predictivePopTransitionSpec = {// edge ->
									when (performanceMode) {
										PerformanceMode.Reduced -> ContentTransform(
											fadeIn(tween(150)),
											fadeOut(tween(100))
										)

										PerformanceMode.Minimal -> ContentTransform(
											EnterTransition.None,
											ExitTransition.None
										)

										PerformanceMode.Normal -> if (preferenceManager.enablePredictiveBackAnimations) {
											val multi =
												1 // if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
											val enter = unveilIn()
												.plus(scaleIn(initialScale = 0.25f))
												.plus(
													slideInHorizontally(
														animationSpec = tween(
															500,
															easing = EaseOutQuart
														),
														initialOffsetX = { (-it * 25) * multi }
													))
											val exit = scaleOut(targetScale = 0.9f)
												.plus(
													slideOutHorizontally(
														animationSpec = tween(
															300,
															easing = EaseOutQuart
														),
														targetOffsetX = { (it / 10) * multi }
													))
											enter togetherWith exit
										} else {
											ContentTransform(
												EnterTransition.None,
												ExitTransition.None
											)
										}
									}
								}
							)
							this@rowScope.AdaptiveAnimatedVisibility(
								visible = showBottomBar,
								modifier = Modifier.align(Alignment.BottomCenter),
								enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it },
								exit = ExitTransition.None
							) {
								RootBottomBar(
									scrolled = scrollManager.isTriggered,
									modifier = Modifier
										.onSizeChanged {
											bottomBarHeight = with(density) { it.height.toDp() }
										}
								)
							}
						}
					}
				}
				if (preferenceManager.checkForUpdates) {
					UpdateSupport.Sheet()
				}
			}
		}
	}
}

private fun navEnter(mode: PerformanceMode, density: Density): EnterTransition = when (mode) {
	PerformanceMode.Normal -> Material3Transitions.SharedXAxisEnterTransition(density)
	PerformanceMode.Reduced -> fadeIn(tween(150)) +
		slideInHorizontally(tween(150)) { it / 10 }

	PerformanceMode.Minimal -> EnterTransition.None
}

private fun navExit(mode: PerformanceMode, density: Density): ExitTransition = when (mode) {
	PerformanceMode.Normal -> Material3Transitions.SharedXAxisExitTransition(density)
	PerformanceMode.Reduced -> fadeOut(tween(100)) +
		slideOutHorizontally(tween(100)) { -it / 10 }

	PerformanceMode.Minimal -> ExitTransition.None
}

private fun navPopEnter(mode: PerformanceMode, density: Density): EnterTransition = when (mode) {
	PerformanceMode.Normal -> Material3Transitions.SharedXAxisPopEnterTransition(density)
	PerformanceMode.Reduced -> fadeIn(tween(150)) +
		slideInHorizontally(tween(150)) { -it / 10 }

	PerformanceMode.Minimal -> EnterTransition.None
}

private fun navPopExit(mode: PerformanceMode, density: Density): ExitTransition = when (mode) {
	PerformanceMode.Normal -> Material3Transitions.SharedXAxisPopExitTransition(density)
	PerformanceMode.Reduced -> fadeOut(tween(100)) +
		slideOutHorizontally(tween(100)) { it / 10 }

	PerformanceMode.Minimal -> ExitTransition.None
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class)
private fun entryProvider(
	backStack: NavBackStack<NavKey>,
	performanceMode: PerformanceMode
): (NavKey) -> (NavEntry<NavKey>) {
	val fadeSpec = when (performanceMode) {
		PerformanceMode.Normal -> ContentTransform(fadeIn(), fadeOut())
		PerformanceMode.Reduced -> ContentTransform(fadeIn(tween(150)), fadeOut(tween(100)))
		PerformanceMode.Minimal -> ContentTransform(EnterTransition.None, ExitTransition.None)
	}

	val navtabMetadata = if (backStack.size == 1)
		listPane("root")
			.plus(transitionSpec { fadeSpec })
			.plus(popTransitionSpec { fadeSpec })
			.plus(predictivePopTransitionSpec { fadeSpec })
	else listPane("root")
	val imageViewMetadata = when (performanceMode) {
		PerformanceMode.Normal -> transitionSpec {
			ContentTransform(fadeIn(), ExitTransition.None)
		}.plus(popTransitionSpec { ContentTransform(EnterTransition.None, fadeOut()) })
			.plus(predictivePopTransitionSpec { ContentTransform(EnterTransition.None, fadeOut()) })

		PerformanceMode.Reduced -> transitionSpec {
			ContentTransform(fadeIn(tween(150)), ExitTransition.None)
		}.plus(popTransitionSpec { ContentTransform(EnterTransition.None, fadeOut(tween(100))) })
			.plus(
				predictivePopTransitionSpec {
					ContentTransform(EnterTransition.None, fadeOut(tween(100)))
				}
			)

		PerformanceMode.Minimal -> transitionSpec {
			ContentTransform(EnterTransition.None, ExitTransition.None)
		}.plus(popTransitionSpec { ContentTransform(EnterTransition.None, ExitTransition.None) })
			.plus(
				predictivePopTransitionSpec {
					ContentTransform(EnterTransition.None, ExitTransition.None)
				}
			)
	}

	return androidx.navigation3.runtime.entryProvider {
		// tabs
		entry<Screen.Library>(metadata = navtabMetadata) {
			LibraryScreen()
		}
		entry<Screen.Starred>(metadata = navtabMetadata) {
			StarredScreen()
		}
		entry<Screen.AlbumList>(metadata = navtabMetadata) { key ->
			AlbumListScreen(key.nested, key.listType)
		}
		entry<Screen.PlaylistList>(metadata = navtabMetadata) { key ->
			PlaylistListScreen(key.nested)
		}
		entry<Screen.ArtistList>(metadata = navtabMetadata) { key ->
			ArtistListScreen(key.nested, key.listType)
		}
		entry<Screen.GenreList>(metadata = navtabMetadata) { key ->
			GenreListScreen(key.nested)
		}
		entry<Screen.GenreDetail> { key ->
			GenreDetailScreen(key.genreName)
		}
		entry<Screen.SongList>(metadata = navtabMetadata) { key ->
			SongListScreen(key.nested, key.listType, key.filters)
		}

		entry<Screen.RadioList>(metadata = navtabMetadata) { key ->
			RadioListScreen(key.nested)
		}

		// misc
		entry<Screen.Login> { key ->
			LoginScreen(showAccounts = key.showAccounts)
		}
		entry<Screen.ImageView>(metadata = imageViewMetadata) { key ->
			ImageViewScreen(
				coverArtId = key.coverArtId,
				title = key.title,
				sharedTransitionKey = key.sharedTransitionKey
			)
		}
		entry<Screen.Chat> {
			ChatScreen()
		}
		entry<Screen.NowPlaying>(
			metadata = NowPlayingSceneStrategy.bottomSheet(maxWidth = Dp.Unspecified)
		) {
			NowPlayingScreen()
		}
		entry<Screen.Lyrics>(metadata = NowPlayingSceneStrategy.bottomSheet(isTransparent = true)) {
			val player = koinInject<PlayerRepository>()
			val playerState by player.uiState.collectAsStateWithLifecycle()
			val song = playerState.currentSong
			LyricsScreen(song)
		}
		entry<Screen.Queue>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
			QueueScreen()
		}
		entry<Screen.PlaybackSpeed>(metadata = BottomSheetSceneStrategy.bottomSheet()) {
			PlaybackSpeedScreen()
		}
		entry<Screen.CollectionDetail>(metadata = detailPane("root")) { key ->
			CollectionDetailScreen(key.collectionId)
		}
		entry<Screen.SongDetailScreen> { key ->
			SongDetailScreen(
				songId = key.songId,
				initialCoverArtId = key.coverArtId
			)
		}
		entry<Screen.SongDetailSheet>(
			metadata = { key ->
				BottomSheetSceneStrategy.bottomSheet(coverArtId = key.coverArtId)
			}
		) { key ->
			SongDetailSheet(
				songId = key.songId,
				initialCoverArtId = key.coverArtId
			)
		}
		entry<Screen.Search>(metadata = navtabMetadata) { key ->
			SearchScreen(key.nested)
		}
		entry<Screen.ShareList> {
			ShareListScreen()
		}
		entry<Screen.ArtistDetail> { key ->
			ArtistDetailScreen(key.artist)
		}

		entry<Screen.Statistics>(metadata = navtabMetadata) { key ->
			StatisticsScreen(key.nested)
		}

		// settings
		entry<Screen.Settings.Root>(metadata = listPane("settings")) {
			SettingsScreen()
		}
		entry<Screen.Settings.Appearance>(metadata = detailPane("settings")) {
			SettingsAppearanceScreen()
		}
		entry<Screen.Settings.BottomAppBar>(metadata = detailPane("settings")) {
			BottomBarScreen()
		}
		entry<Screen.Settings.NowPlaying>(metadata = detailPane("settings")) {
			SettingsNowPlayingScreen()
		}
		entry<Screen.Settings.Playback>(metadata = detailPane("settings")) {
			SettingsPlaybackScreen()
		}
		entry<Screen.Settings.Effects>(metadata = detailPane("settings")) {
			AudioEffectsScreen()
		}
		entry<Screen.Settings.Developer>(metadata = detailPane("settings")) {
			SettingsDeveloperScreen()
		}
		entry<Screen.Settings.About>(metadata = detailPane("settings")) {
			SettingsAboutScreen()
		}
		entry<Screen.Settings.DataStorage>(metadata = detailPane("settings")) {
			SettingsDataStorageScreen()
		}
		entry<Screen.Settings.LocalLibrary> {
			SettingsLocalLibraryScreen()
		}
		entry<Screen.Settings.Fonts> {
			FontsScreen()
		}
		entry<Screen.Settings.Themes> {
			SettingsThemesScreen()
		}
		entry<Screen.Settings.ConnectionOptions> {
			SettingsConnectionOptionsScreen()
		}
		entry<Screen.Settings.AlternativeAddresses> {
			SettingsAlternativeAddressesScreen()
		}
		entry<Screen.Settings.CustomHeaders> {
			SettingsCustomHeadersScreen()
		}
		entry<Screen.Settings.StreamingQuality> {
			SettingsStreamingQualityScreen()
		}
		entry<Screen.Settings.DownloadQuality> {
			SettingsDownloadQualityScreen()
		}
		entry<Screen.Settings.Logs> {
			SettingsLogsScreen()
		}
		entry<Screen.Settings.AppIcon>(metadata = detailPane("settings")) {
			SettingsAppIconScreen()
		}
		entry<Screen.Settings.Equalizer> {
			SettingsEqualizerScreen()
		}
	}
}
