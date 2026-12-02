/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.login

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.domain.manager.session.LoginManager
import paige.navic.domain.server.AuthMethod
import paige.navic.domain.server.ServerType
import paige.navic.ui.screen.login.component.HorizontalPagerAnimationSpec
import paige.navic.ui.screen.login.component.NavigableHorizontalPager
import paige.navic.ui.screen.login.page.LoginPage
import paige.navic.ui.screen.login.page.LocalLibraryPage
import paige.navic.ui.screen.login.page.ServerPage
import paige.navic.ui.screen.login.viewmodel.LoginViewModel

private enum class Page {
	Server, Login
}

@Composable
fun LoginScreen(
	showAccounts: Boolean
) {
	val viewModel = koinViewModel<LoginViewModel>()
	val loginManager = koinInject<LoginManager>()
	val authMethod by viewModel.authMethod.collectAsStateWithLifecycle()
	val serverType by viewModel.serverType.collectAsStateWithLifecycle()

	val pagerState = rememberPagerState(
		initialPage = 0,
		pageCount = { Page.entries.count() }
	)
	val pagerScope = rememberCoroutineScope()

	val focusManager = LocalFocusManager.current

	LaunchedEffect(pagerState.settledPage) {
		if (pagerState.settledPage == Page.Server.ordinal) {
			loginManager.cancelLogin()
		}
	}

	NavigableHorizontalPager(
		modifier = Modifier.fillMaxSize(),
		state = pagerState,
		userScrollEnabled = authMethod != null
	) { index, pageModifier ->
		val page = Page.entries[index]
		when (page) {
			Page.Server -> ServerPage(
				modifier = pageModifier,
				showAccounts = showAccounts,
				onServerTypeChanged = {
					loginManager.selectServerType(it)
					viewModel.selectServerType(it)
					viewModel.selectAuthMethod(AuthMethod.Token)

					pagerScope.launch {
						pagerState.animateScrollToPage(
							Page.Login.ordinal,
							animationSpec = HorizontalPagerAnimationSpec
						)
					}
				},
				onAccountSelected = { account ->
					loginManager.fillFor(account)
					viewModel.selectAuthMethod(account.authMethod)
					viewModel.selectServerType(account.serverType)

					focusManager.clearFocus(true)

					pagerScope.launch {
						pagerState.animateScrollToPage(
							Page.Login.ordinal,
							animationSpec = HorizontalPagerAnimationSpec
						)
					}
				}
			)

			Page.Login -> {
				val selectedAuthMethod = authMethod
				val selectedServerType = serverType
				if (selectedAuthMethod != null && selectedServerType != null) {
					when (selectedServerType) {
						ServerType.LOCAL -> LocalLibraryPage(
							modifier = pageModifier,
							onNavigateBack = {
								pagerScope.launch {
									pagerState.animateScrollToPage(
										Page.Server.ordinal,
										animationSpec = HorizontalPagerAnimationSpec
									)
								}
							}
						)

						else -> LoginPage(
							modifier = pageModifier,
							authMethod = selectedAuthMethod,
							onNavigateBack = {
								focusManager.clearFocus(true)
								pagerScope.launch {
									pagerState.animateScrollToPage(
										0,
										animationSpec = HorizontalPagerAnimationSpec
									)
								}
							}
						)
					}
				}
			}
		}
	}
}
