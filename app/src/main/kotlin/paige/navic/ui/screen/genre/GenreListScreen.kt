/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.genre

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.R.string.info_no_genres
import paige.navic.core.navigation.PersistentViewModelStoreOwner
import paige.navic.core.ui.component.PullToRefreshBox
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.core.ui.util.withoutTop
import paige.navic.domain.model.state.UiState
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.layout.ArtGrid
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.screen.genre.component.GenreListScreenCard
import paige.navic.ui.screen.genre.component.GenreListScreenCardPlaceholder
import paige.navic.ui.screen.genre.viewmodel.GenreListViewModel
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun GenreListScreen(
	nested: Boolean
) {
	val viewModel = koinViewModel<GenreListViewModel>(
		viewModelStoreOwner = if (nested) {
			LocalViewModelStoreOwner.current!!
		} else {
			koinInject<PersistentViewModelStoreOwner>()
		}
	)
	val genresState by viewModel.uiState.collectAsStateWithLifecycle()
	val genresLazyItems = genresState.data?.collectAsLazyPagingItems()
	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	val rootViewModel = koinViewModel<RootViewModel>()
	LaunchedEffect(Unit) {
		rootViewModel.events.collect { event ->
			if (event is RootViewModel.Event.ScrollToTop) {
				viewModel.gridState.animateScrollToItem(0)
			}
		}
	}

	Scaffold(
		topBar = {
			if (!nested) {
				RootTopBar(
					{ Text(stringResource(R.string.title_genres)) },
					scrollBehavior
				)
			} else {
				NestedTopBar({ Text(stringResource(R.string.title_genres)) })
			}
		},
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		val isLoading =
			genresState is UiState.Loading || genresLazyItems?.loadState?.refresh is LoadState.Loading
		val itemCount = genresLazyItems?.itemCount ?: 0

		PullToRefreshBox(
			modifier = Modifier
				.padding(top = innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surface),
			finished = !isLoading,
			onRefresh = { viewModel.refreshGenres(true) },
			key = genresState
		) {
			ArtGrid(
				modifier = if (!nested)
					Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
				else Modifier,
				contentPadding = innerPadding.withoutTop(),
				state = viewModel.gridState,
				verticalArrangement = if (itemCount == 0 && !isLoading)
					Arrangement.Center
				else Arrangement.spacedBy(12.dp),
				columns = GridCells.Fixed(2)
			) {
				if (itemCount > 0 && genresLazyItems != null) {
					items(itemCount) { index ->
						GenreListScreenCard(
							genre = genresLazyItems[index] ?: return@items
						)
					}
				} else if (isLoading) {
					items(10) {
						GenreListScreenCardPlaceholder()
					}
				} else {
					item(span = { GridItemSpan(maxLineSpan) }) {
						ContentUnavailable(
							label = stringResource(info_no_genres)
						)
					}
				}
			}
		}
	}
}
