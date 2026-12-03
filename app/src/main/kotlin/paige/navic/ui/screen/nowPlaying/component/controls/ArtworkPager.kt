/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.nowPlaying.component.controls

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.koin.compose.koinInject
import paige.navic.di.LocalNavStack
import paige.navic.domain.model.settings.CoverArtTapAction
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.nowPlaying.component.NowPlayingArtwork
import kotlin.time.Duration.Companion.milliseconds

@OptIn(FlowPreview::class)
@Composable
fun NowPlayingArtworkPager(
	modifier: Modifier = Modifier,
	isLandscape: Boolean
) {
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	val player = koinInject<PlayerRepository>()
	val playerState by player.uiState.collectAsStateWithLifecycle()
	val songs by player.queue.collectAsStateWithLifecycle()
	val activeQueue = remember(
		songs,
		playerState.queueSize,
		playerState.isShuffleEnabled,
		playerState.shuffleOrder
	) {
		playerState.activeQueue(songs)
	}
	val semaphore = remember { Semaphore(permits = 2) }

	val pagerState = rememberPagerState(
		initialPage = playerState.activeIndex.coerceAtLeast(0),
		pageCount = { playerState.queueSize }
	)

	// shuffle/reorder only changes the display index, not the song: jumping without the
	// swipe animation avoids a long animateScrollToPage+snap on big queues
	var lastSongId by remember { mutableStateOf(playerState.currentSong?.id) }

	LaunchedEffect(playerState.activeIndex, playerState.queueSize) {
		val songId = playerState.currentSong?.id
		val sameSong = songId != null && songId == lastSongId
		lastSongId = songId

		if (pagerState.isScrollInProgress) return@LaunchedEffect

		semaphore.withPermit {
			val target = playerState.activeIndex
			if (target == -1 || target == pagerState.currentPage) return@withPermit
			if (playerState.activeQueue(songs).getOrNull(target)?.id != songId) return@withPermit

			if (sameSong) {
				pagerState.scrollToPage(target)
			} else {
				pagerState.animateScrollToPage(target)
			}
		}
	}

	LaunchedEffect(pagerState) {
		pagerState.interactionSource.interactions
			.debounce(500.milliseconds)
			.filterIsInstance<DragInteraction.Stop>()
			.collect {
				val page = pagerState.settledPage

				if (page != playerState.activeIndex && page in 0 until playerState.queueSize) {
					val wasPaused = playerState.isPaused
					player.playAt(playerState.normalIndex(page))
					if (wasPaused) {
						player.pause()
					}
				}
			}
	}

	HorizontalPager(
		modifier = modifier,
		state = pagerState,
		contentPadding = PaddingValues(horizontal = if (isLandscape) 0.dp else 8.dp),
		userScrollEnabled = preferenceManager.swipeToSkip,
		overscrollEffect = null
	) { page ->
		val song = activeQueue.getOrNull(page) ?: return@HorizontalPager
		val tapAction = preferenceManager.nowPlayingCoverArtAction
		val enabled = pagerState.settledPage == page
			&& tapAction != CoverArtTapAction.Disabled
		Box(
			modifier = Modifier.fillMaxSize(),
			contentAlignment = Alignment.Center
		) {
			NowPlayingArtwork(
				song = song,
				isLandscape = isLandscape,
				onClick = if (enabled) dropUnlessResumed {
					when (tapAction) {
						CoverArtTapAction.ShowLyrics -> backStack.add(Screen.Lyrics)
					}
				} else null
			)
		}
	}
}
