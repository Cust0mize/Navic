/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import paige.navic.R
import paige.navic.core.navigation.LocalNavStack
import paige.navic.core.navigation.PersistentViewModelStoreOwner
import paige.navic.core.navigation.Screen
import paige.navic.core.ui.component.PullToRefreshBox
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.domain.model.DomainArtist
import paige.navic.domain.model.DomainArtistListType
import paige.navic.domain.model.state.UiState
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.layout.ArtGridItem
import paige.navic.ui.component.layout.RootBottomBarSpace
import paige.navic.ui.component.layout.RootTopBar
import paige.navic.ui.screen.artist.component.ArtistListScreenContent
import paige.navic.ui.screen.artist.component.ArtistListScreenSortButton
import paige.navic.ui.screen.artist.viewmodel.ArtistListViewModel
import paige.navic.ui.screen.library.dialog.LibraryDialog
import paige.navic.ui.screen.library.dialog.LibraryDialogActions
import paige.navic.ui.screen.library.dialog.LibraryDialogHost
import paige.navic.ui.screen.library.dialog.LibraryDialogViewModel
import paige.navic.ui.viewmodel.RootViewModel

@Composable
fun ArtistListScreen(
	nested: Boolean = false,
	listType: DomainArtistListType? = null
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val selectedViewMode = preferenceManager.artistListViewMode

	val viewModel = koinViewModel<ArtistListViewModel>(
		key = listType.toString(),
		parameters = { parametersOf(listType) },
		viewModelStoreOwner = if (nested) {
			LocalViewModelStoreOwner.current!!
		} else {
			koinInject<PersistentViewModelStoreOwner>()
		}
	)
	val dialogViewModel = koinViewModel<LibraryDialogViewModel>()
	val dialog by dialogViewModel.dialog.collectAsStateWithLifecycle()

	val state by viewModel.uiState.collectAsStateWithLifecycle()
	val lazyPagingItems = state.data?.items?.collectAsLazyPagingItems()

	val selectedSorting by viewModel.listType.collectAsStateWithLifecycle()
	val selectedFilters by viewModel.selectedFilters.collectAsStateWithLifecycle()
	val letterCounts by viewModel.letterCounts.collectAsStateWithLifecycle()
	val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

	val player = koinInject<PlayerRepository>()

	val actions: @Composable RowScope.() -> Unit = {
		ArtistListScreenSortButton(
			nested = nested,
			selectedSorting = selectedSorting,
			onSetSorting = { viewModel.setListType(it) },
			selectedViewMode = selectedViewMode,
			onSetViewMode = { preferenceManager.artistListViewMode = it },
			selectedFilters = selectedFilters,
			onToggleFilter = { viewModel.toggleFilter(it) }
		)
	}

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
					{ Text(stringResource(R.string.title_artists)) },
					scrollBehavior,
					actions
				)
			} else {
				NestedTopBar({ Text(stringResource(R.string.title_artists)) }, actions)
			}
		},
		bottomBar = { RootBottomBarSpace() }
	) { innerPadding ->
		val isLoading =
			state is UiState.Loading || lazyPagingItems?.loadState?.refresh is LoadState.Loading

		PullToRefreshBox(
			modifier = Modifier
				.padding(top = innerPadding.calculateTopPadding())
				.background(MaterialTheme.colorScheme.surface),
			finished = !isLoading,
			onRefresh = { viewModel.refreshArtists(true) },
			key = state
		) {
			ArtistListScreenContent(
				artists = lazyPagingItems,
				isLoading = isLoading,
				letterCounts = letterCounts,
				selectedSorting = selectedSorting,
				selectedViewMode = selectedViewMode,
				gridState = viewModel.gridState,
				scrollBehavior = scrollBehavior,
				innerPadding = innerPadding,
				nested = nested,
				onSelectArtist = { dialogViewModel.show(LibraryDialog.ArtistSheet(it)) }
			)
		}
	}

	LibraryDialogHost(
		dialog = dialog,
		onDismiss = dialogViewModel::dismiss,
		onShow = dialogViewModel::show,
		actions = LibraryDialogActions(
			setArtistStarred = { id, starred -> viewModel.starArtist(id, starred) },
			playArtistNext = { viewModel.playArtistAlbumsNext(player, it) },
			addArtistToQueue = { viewModel.addArtistAlbumsToQueue(player, it) }
		)
	)
}

@Composable
fun ArtistListScreenGridItem(
	modifier: Modifier = Modifier,
	artist: DomainArtist,
	onLongClick: () -> Unit
) {
	val backStack = LocalNavStack.current

	ArtGridItem(
		modifier = modifier,
		onClick = dropUnlessResumed {
			backStack.add(Screen.ArtistDetail(artist.id))
		},
		onLongClick = onLongClick,
		coverArtId = artist.coverArtId,
		title = artist.name,
		subtitle = pluralStringResource(
			R.plurals.count_albums,
			artist.albumCount,
			artist.albumCount
		)
	)
}
