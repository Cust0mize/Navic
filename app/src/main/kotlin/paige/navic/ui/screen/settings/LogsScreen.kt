/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.cancellable
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import paige.navic.R
import paige.navic.core.ui.component.TooltipBox
import paige.navic.core.ui.component.toolbar.NestedTopBar
import paige.navic.core.ui.component.toolbar.TopBarButton
import paige.navic.domain.manager.ui.LogManager
import paige.navic.domain.parser.LogLine
import paige.navic.icons.Icons
import paige.navic.icons.outlined.ArrowDown
import paige.navic.icons.outlined.Copy
import paige.navic.icons.outlined.Delete
import paige.navic.icons.outlined.Save
import java.util.Date

@Composable
fun SettingsLogsScreen() {
	@Suppress("DEPRECATION")
	val clipboardManager = LocalClipboardManager.current

	val logManager = koinInject<LogManager>()
	val lines = remember { mutableStateListOf<LogLine>() }
	val selectedLines = remember { mutableStateListOf<LogLine>() }

	val listState = rememberLazyListState()
	val isAtBottom by remember {
		derivedStateOf {
			val layoutInfo = listState.layoutInfo
			val totalItems = layoutInfo.totalItemsCount
			val lastIdx = layoutInfo.visibleItemsInfo.lastOrNull()?.index
			return@derivedStateOf (lastIdx == totalItems - 1) || totalItems == 0
		}
	}
	val isSelecting = selectedLines.isNotEmpty()

	val scope = rememberCoroutineScope()

	LaunchedEffect(Unit) {
		logManager.logFlow().cancellable().collect {
			lines += it
			if (isAtBottom && !isSelecting) {
				listState.requestScrollToItem(lines.lastIndex)
			}
			if (lines.size > 500) lines.removeAt(0)
		}
	}

	val context = LocalContext.current
	val picker = rememberLauncherForActivityResult(
		ActivityResultContracts.CreateDocument("text/*")
	) { uri ->
		val uri = uri ?: return@rememberLauncherForActivityResult
		val lines = selectedLines.takeIf { it.isNotEmpty() } ?: lines
		val contentResolver = context.contentResolver
		scope.launch(Dispatchers.IO) {
			contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
				lines.forEach {
					writer.append(it.rawText)
					writer.newLine()
				}
			}
		}
	}

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(R.string.title_logs)) },
				actions = {
					TooltipBox(
						text = if (isSelecting) {
							stringResource(R.string.action_save_selected_logs_to_file)
						} else {
							stringResource(R.string.action_save_logs_to_file)
						}
					) {
						TopBarButton(
							onClick = {
								picker.launch("${context.packageName}-${Date().toInstant()}.log")
							},
							enabled = lines.isNotEmpty()
						) {
							Icon(
								imageVector = Icons.Outlined.Save,
								contentDescription = stringResource(R.string.action_save)
							)
						}
					}
					TopBarButton(
						onClick = {
							lines.clear()
							logManager.clearLogs()
						},
						enabled = lines.isNotEmpty()
					) {
						Icon(
							imageVector = Icons.Outlined.Delete,
							contentDescription = stringResource(R.string.action_delete)
						)
					}
				}
			)
		},
		floatingActionButton = {
			FloatingActionButton(
				modifier = Modifier.animateFloatingActionButton(
					visible = isSelecting || !isAtBottom,
					alignment = Alignment.BottomEnd
				),
				containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
				onClick = dropUnlessResumed {
					if (isSelecting) {
						val text = selectedLines.joinToString("\n") { it.rawText }
						clipboardManager.setText(AnnotatedString(text))
					} else {
						scope.launch {
							listState.animateScrollToItem(lines.lastIndex)
						}
					}
				}
			) {
				val icon = if (isSelecting) {
					Icons.Outlined.Copy
				} else {
					Icons.Outlined.ArrowDown
				}
				val label = if (isSelecting) {
					stringResource(R.string.action_copy)
				} else {
					stringResource(R.string.action_scroll_down)
				}
				Icon(
					imageVector = icon,
					contentDescription = label,
					modifier = Modifier.size(26.dp)
				)
			}
		}
	) { innerPadding ->
		CompositionLocalProvider(
			LocalMinimumInteractiveComponentSize provides 0.dp
		) {
			LazyColumn(
				modifier = Modifier.horizontalScroll(rememberScrollState()),
				state = listState,
				contentPadding = innerPadding
			) {
				items(
					items = lines.toImmutableList(),
					key = { it.id }
				) { line ->
					val selected = line in selectedLines
					LogLineRow(
						line = line,
						selected = selected,
						isSelecting = isSelecting,
						onLongClick = {
							if (selected) {
								selectedLines.remove(line)
							} else {
								selectedLines.add(line)
							}
						}
					)
				}
			}
		}
	}

	BackHandler(enabled = isSelecting) {
		selectedLines.clear()
	}
}

@Composable
private fun LogLineRow(
	line: LogLine,
	selected: Boolean,
	isSelecting: Boolean,
	onLongClick: () -> Unit
) {
	@Suppress("DEPRECATION")
	val clipboardManager = LocalClipboardManager.current
	Surface(
		modifier = Modifier.combinedClickable(
			onClick = {
				if (isSelecting) {
					onLongClick()
				} else {
					clipboardManager.setText(AnnotatedString(line.rawText))
				}
			},
			onLongClick = onLongClick
		),
		color = if (selected)
			MaterialTheme.colorScheme.primaryContainer
		else MaterialTheme.colorScheme.surface
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically
		) {
			if (isSelecting) {
				Checkbox(
					modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.5.dp),
					checked = selected,
					onCheckedChange = { onLongClick() }
				)
			} else {
				Box(
					modifier = Modifier
						.padding(horizontal = 3.dp, vertical = 1.5.dp)
						.size(22.dp)
						.clip(MaterialTheme.shapes.extraSmall)
						.background(line.type.backgroundColor()),
					contentAlignment = Alignment.Center
				) {
					Text(
						text = line.type.name.first().toString(),
						fontSize = 12.sp,
						color = line.type.contentColor()
					)
				}
			}

			Text(
				text = line.text,
				fontFamily = FontFamily.Monospace,
				fontSize = 12.sp,
				maxLines = 1
			)
		}
	}
}
