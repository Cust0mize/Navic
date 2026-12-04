/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package paige.navic.ui.screen.queue

import android.annotation.SuppressLint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingData
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import paige.navic.R
import paige.navic.database.entity.QueueSong
import paige.navic.designsystem.theme.defaultFont
import paige.navic.di.LocalNavStack
import paige.navic.di.LocalSetSheetGesturesEnabled
import paige.navic.di.LocalSheetState
import paige.navic.domain.manager.ui.SnackBarManager
import paige.navic.domain.model.settings.QueueInfoType
import paige.navic.domain.model.snackbars.SnackBarEvent
import paige.navic.domain.repository.PlayerStateRepository
import paige.navic.icons.Icons
import paige.navic.icons.outlined.PlaylistAdd
import paige.navic.playback.PlayerRepository
import paige.navic.preferences.PreferenceManager
import paige.navic.ui.component.common.ContentUnavailable
import paige.navic.ui.component.sheet.ModalBottomSheet
import paige.navic.ui.component.snackbar.NavicSnackBar
import paige.navic.ui.component.snackbar.SwipeableSnackBarHost
import paige.navic.ui.core.PlayerUiState
import paige.navic.ui.navigation.Screen
import paige.navic.ui.screen.playlist.dialog.PlaylistCreateDialog
import paige.navic.ui.screen.queue.component.QueueScreenItem
import paige.navic.ui.screen.queue.viewmodel.QueueViewModel
import kotlin.time.Duration.Companion.milliseconds

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun QueueSheet(onDismissRequest: () -> Unit) {
	val viewModel = koinViewModel<QueueViewModel>()
	val player = koinInject<PlayerRepository>()
	val lastState = koinInject<PlayerStateRepository>()

	var initialState by remember(player) {
		mutableStateOf<PlayerUiState?>(null)
	}

	LaunchedEffect(player, lastState) {
		initialState = lastState.getState()
	}

	val playerState by remember(player) {
		player.uiState
	}.collectAsStateWithLifecycle(
		initialValue = initialState ?: PlayerUiState()
	)
	val songs by remember(player) {
		player.queue
	}.collectAsStateWithLifecycle()

	val queue = remember(
		songs,
		playerState.queueSize,
		playerState.isShuffleEnabled,
		playerState.shuffleOrder
	) {
		playerState.activeQueue(songs)
	}

	val sheetState = rememberBottomSheetState(
		initialValue = SheetValue.Hidden,
		enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
	)
	var sheetGesturesEnabled by remember { mutableStateOf(true) }
	val setSheetGesturesEnabled: (Boolean) -> Unit = { sheetGesturesEnabled = it }

	val downloadedSongs by viewModel.downloadedSongs.collectAsStateWithLifecycle()
	val haptic = LocalHapticFeedback.current
	val preferenceManager = koinInject<PreferenceManager>()
	val backStack = LocalNavStack.current
	var playlistDialogShown by rememberSaveable { mutableStateOf(false) }

	val snackBarState = remember { SnackbarHostState() }
	val snackBarManager = koinInject<SnackBarManager>()
	val context = LocalContext.current

	LaunchedEffect(Unit) {
		snackBarManager.events.collectLatest { event ->
			if (event !is SnackBarEvent.Actionable) return@collectLatest

			val actionLabelRes = event.actionLabelRes
			val actionLabel = actionLabelRes?.let { context.getString(it) }
			val duration = if (actionLabelRes != null) {
				SnackbarDuration.Long
			} else {
				SnackbarDuration.Short
			}
			val result = snackBarState.showSnackbar(
				message = with(context) { resources.getString(event.resource, *event.args.toTypedArray()) },
				actionLabel = actionLabel,
				duration = duration
			)
			if (result == SnackbarResult.ActionPerformed) {
				event.onAction?.invoke(context)
			}
		}
	}

	CompositionLocalProvider(
		LocalSheetState provides sheetState,
		LocalSetSheetGesturesEnabled provides setSheetGesturesEnabled
	) {
		ModalBottomSheet(
			onDismissRequest = onDismissRequest,
			sheetState = sheetState,
			sheetGesturesEnabled = sheetGesturesEnabled,
			dragHandle = {
				Surface(
					modifier = Modifier.padding(vertical = 5.dp),
					color = MaterialTheme.colorScheme.primary,
					shape = CircleShape
				) {
					Box(Modifier.size(width = 32.dp, height = 4.dp))
				}
			}
		) {
			Box(modifier = Modifier.fillMaxSize()) {
				Column(modifier = Modifier.fillMaxSize()) {
					if (queue.isNotEmpty()) {
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = 24.dp, vertical = 8.dp),
							horizontalArrangement = Arrangement.SpaceBetween,
							verticalAlignment = Alignment.CenterVertically
						) {
							Row(
								modifier = Modifier
									.weight(1f)
									.clickable {
										preferenceManager.queueInfoType =
											when (preferenceManager.queueInfoType) {
												QueueInfoType.Full -> QueueInfoType.Remaining
												QueueInfoType.Remaining -> QueueInfoType.Full
											}
									},
								verticalAlignment = Alignment.CenterVertically
							) {
								QueueInfoText(
									player = player,
									queue = queue,
									currentIndex = playerState.activeIndex
								)
							}
							Row(
								modifier = Modifier.padding(start = 8.dp),
								horizontalArrangement = Arrangement.spacedBy(8.dp),
								verticalAlignment = Alignment.CenterVertically
							) {
								IconButton(
									onClick = { playlistDialogShown = true },
									colors = IconButtonDefaults.filledTonalIconButtonColors(),
									modifier = Modifier.height(36.dp)
								) {
									Icon(
										Icons.Outlined.PlaylistAdd,
										contentDescription = stringResource(R.string.action_save_as_playlist),
										modifier = Modifier.size(20.dp)
									)
								}
								FilledTonalButton(
									onClick = {
										haptic.performHapticFeedback(HapticFeedbackType.LongPress)
										val currentSize = queue.size
										player.clearQueue()
										if (currentSize <= 1) {
											backStack.remove(Screen.NowPlaying)
										}
									},
									colors = ButtonDefaults.filledTonalButtonColors(),
									contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
									modifier = Modifier.height(36.dp)
								) {
									Text(stringResource(R.string.action_clear_queue))
								}
							}
						}
					}

					QueueList(
						modifier = Modifier
							.fillMaxSize()
							.navigationBarsPadding(),
						pagingData = viewModel.queue,
						queueSize = playerState.queueSize,
						sheetState = sheetState,
						currentIndex = playerState.activeIndex,
						currentSongId = playerState.currentSong?.id,
						isPaused = playerState.isPaused,
						downloadedSongs = downloadedSongs,
						onPlay = { index ->
							if (playerState.activeIndex != index) {
								player.playAt(
									index = playerState.normalIndex(index),
									restart = true
								)
							}
						},
						onRemove = { index ->
							haptic.performHapticFeedback(HapticFeedbackType.LongPress)
							player.removeFromQueue(index)
						},
						onMove = { from, to ->
							haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
							player.moveQueueItem(from, to)
						},
						setSheetGesturesEnabled = setSheetGesturesEnabled
					)
				}

				Box(
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.navigationBarsPadding()
						.padding(bottom = 16.dp)
				) {
					SwipeableSnackBarHost(
						hostState = snackBarState
					) { snackBarData, offset ->
						NavicSnackBar(
							snackBarData = snackBarData,
							modifier = Modifier.offset(x = offset)
						)
					}
				}
			}
		}
	}

	if (playlistDialogShown) {
		PlaylistCreateDialog(
			songIds = queue.map { it.id }.toPersistentList(),
			onDismissRequest = { playlistDialogShown = false },
			onRefresh = {}
		)
	}
}

@Composable
private fun QueueList(
	modifier: Modifier,
	pagingData: Flow<PagingData<QueueSong>>,
	queueSize: Int,
	sheetState: SheetState,
	currentIndex: Int,
	currentSongId: String?,
	isPaused: Boolean,
	downloadedSongs: Map<String, String>,
	onPlay: (Int) -> Unit,
	onRemove: (Int) -> Unit,
	onMove: (Int, Int) -> Unit,
	setSheetGesturesEnabled: (Boolean) -> Unit
) {
	if (queueSize == 0) {
		ContentUnavailable(
			label = stringResource(R.string.info_no_queue),
			modifier = modifier
		)
		return
	}

	val adapter = remember { QueuePagingAdapter() }

	LaunchedEffect(adapter, pagingData) {
		pagingData.collectLatest { adapter.submitData(it) }
	}

	SideEffect {
		adapter.update(
			currentIndex = currentIndex,
			totalCount = queueSize,
			currentSongId = currentSongId,
			isPaused = isPaused,
			downloadedSongs = downloadedSongs,
			onPlay = onPlay,
			onRemove = onRemove,
			onMove = onMove
		)
	}

	AndroidView(
		modifier = modifier
			.padding(horizontal = 12.dp)
			.clipToBounds(),
		factory = { context ->
			QueueRecyclerView(context, sheetState, setSheetGesturesEnabled).apply {
				overScrollMode = View.OVER_SCROLL_NEVER
				itemAnimator = null
				layoutManager = LinearLayoutManager(context)
				isNestedScrollingEnabled = true
				clipToOutline = true
				addItemDecoration(object : RecyclerView.ItemDecoration() {
					override fun getItemOffsets(
						outRect: Rect,
						view: View,
						parent: RecyclerView,
						state: RecyclerView.State
					) {
						if (parent.getChildAdapterPosition(view) > 0) {
							outRect.top = (3 * resources.displayMetrics.density).toInt()
						}
					}
				})
				this.adapter = adapter
				adapter.onDragStateChanged = { dragging ->
					isItemDragging = dragging
					parent?.requestDisallowInterceptTouchEvent(dragging)
					setSheetGesturesEnabled(!dragging)
				}
				val touchHelper = ItemTouchHelper(adapter.touchCallback)
				touchHelper.attachToRecyclerView(this)
				adapter.attachTouchHelper(touchHelper)
			}
		}
	)
}

// this almost helped me, almost...
// https://stackoverflow.com/questions/56012918/recyclerview-in-bottomsheet-not-working-as-expected
@SuppressLint("ViewConstructor")
private class QueueRecyclerView(
	context: android.content.Context,
	private val sheetState: SheetState,
	private val setSheetGesturesEnabled: (Boolean) -> Unit
) : RecyclerView(context) {
	private var lastY = 0f
	var isItemDragging = false

	override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
		if (isItemDragging) {
			parent?.requestDisallowInterceptTouchEvent(true)
			setSheetGesturesEnabled(false)
			return super.onInterceptTouchEvent(event)
		}

		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				lastY = event.y
				parent?.requestDisallowInterceptTouchEvent(
					canScrollVertically(-1) || canScrollVertically(1)
				)
			}
			MotionEvent.ACTION_MOVE -> {
				val draggingDown = event.y - lastY > 0
				lastY = event.y

				if (draggingDown && !canScrollVertically(-1)) {
					parent?.requestDisallowInterceptTouchEvent(false)
					setSheetGesturesEnabled(true)
				} else {
					setSheetGesturesEnabled(false)
				}
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
				parent?.requestDisallowInterceptTouchEvent(false)
		}
		return super.onInterceptTouchEvent(event)
	}

	override fun startNestedScroll(axes: Int, type: Int): Boolean =
		!isItemDragging && !sheetState.isAnimationRunning && super.startNestedScroll(axes, type)
}

private class QueuePagingAdapter :
	PagingDataAdapter<QueueSong, QueuePagingAdapter.ViewHolder>(QueueSongDiff) {
	var onDragStateChanged: (Boolean) -> Unit = {}

	private var currentIndex = 0
	private var totalCount = 0
	private var currentSongId: String? = null
	private var isPaused = true
	private var downloadedSongs = emptyMap<String, String>()
	private var onPlay: (Int) -> Unit = {}
	private var onRemove: (Int) -> Unit = {}
	private var onMove: (Int, Int) -> Unit = { _, _ -> }
	private var scrollToCurrentPending = false

	// local order while dragging, paging can't be reordered in place
	private var dragItems: List<QueueSong>? = null
	private var dragStartPosition = RecyclerView.NO_POSITION
	private var draggingPosition = RecyclerView.NO_POSITION
	private var pendingMove: Pair<Int, Int>? = null
	private var touchHelper: ItemTouchHelper? = null
	private var recyclerView: RecyclerView? = null

	init {
		// the current song may only be known after the first page loads
		addOnPagesUpdatedListener {
			pendingMove?.let { (from, to) ->
				pendingMove = null
				notifyItemMoved(to, from)
				dragItems = null
				refreshBoundItems()
			}
			if (scrollToCurrentPending) scrollToCurrent()
		}
	}

	override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
		this.recyclerView = recyclerView
		if (scrollToCurrentPending) scrollToCurrent()
	}

	override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
		this.recyclerView = null
	}

	fun attachTouchHelper(touchHelper: ItemTouchHelper) {
		this.touchHelper = touchHelper
	}

	val touchCallback = object : ItemTouchHelper.SimpleCallback(
		ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
	) {
		override fun onMove(
			recyclerView: RecyclerView,
			viewHolder: RecyclerView.ViewHolder,
			target: RecyclerView.ViewHolder
		): Boolean {
			val from = viewHolder.bindingAdapterPosition
			val to = target.bindingAdapterPosition
			val items = dragItems
			if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION ||
				from == to || items == null
			) return false

			val mutableItems = items.toMutableList()
			mutableItems.add(to, mutableItems.removeAt(from))
			dragItems = mutableItems
			currentIndex = when (currentIndex) {
				from -> to
				in (from + 1)..to -> currentIndex - 1
				in to..<from -> currentIndex + 1
				else -> currentIndex
			}
			draggingPosition = to
			notifyItemMoved(from, to)
			refreshBoundItems()
			return true
		}

		override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
			super.onSelectedChanged(viewHolder, actionState)
			if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
				onDragStateChanged(true)
				dragStartPosition = viewHolder.bindingAdapterPosition
				draggingPosition = dragStartPosition
				dragItems = snapshot().filterNotNull()
				(viewHolder as? ViewHolder)?.isItemDragging = true
				viewHolder.itemView.elevation = 8f
			}
		}

		override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
			super.clearView(recyclerView, viewHolder)
			onDragStateChanged(false)
			viewHolder.itemView.elevation = 0f
			(viewHolder as? ViewHolder)?.isItemDragging = false

			val from = dragStartPosition
			val to = draggingPosition

			dragStartPosition = RecyclerView.NO_POSITION
			draggingPosition = RecyclerView.NO_POSITION

			if (from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION && from != to) {
				pendingMove = from to to
				onMove(from, to)
			} else {
				dragItems = null
				refreshBoundItems()
			}
		}

		override fun getAnimationDuration(
			recyclerView: RecyclerView,
			animationType: Int,
			animateDx: Float,
			animateDy: Float
		): Long = 0L

		override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit
	}

	fun update(
		currentIndex: Int,
		totalCount: Int,
		currentSongId: String?,
		isPaused: Boolean,
		downloadedSongs: Map<String, String>,
		onPlay: (Int) -> Unit,
		onRemove: (Int) -> Unit,
		onMove: (Int, Int) -> Unit
	) {
		this.onPlay = onPlay
		this.onRemove = onRemove
		this.onMove = onMove

		val songChanged = this.currentSongId != currentSongId
		val stateChanged = this.currentIndex != currentIndex ||
			this.totalCount != totalCount ||
			this.isPaused != isPaused ||
			this.downloadedSongs != downloadedSongs
		this.currentIndex = currentIndex
		this.totalCount = totalCount
		this.currentSongId = currentSongId
		this.isPaused = isPaused
		this.downloadedSongs = downloadedSongs

		if (stateChanged) refreshBoundItems()
		if (songChanged && currentIndex >= 0) {
			scrollToCurrentPending = true
			scrollToCurrent()
		}
	}

	private fun scrollToCurrent() {
		val recyclerView = recyclerView ?: return
		val count = itemCount
		if (count == 0) return
		scrollToCurrentPending = false
		val target = currentIndex.coerceIn(0, count - 1)
		recyclerView.post { recyclerView.scrollToPosition(target) }
	}

	private fun songAt(position: Int): QueueSong? =
		dragItems?.getOrNull(position) ?: getItem(position)

	private fun refreshBoundItems() {
		val recyclerView = recyclerView ?: return
		for (i in 0 until recyclerView.childCount) {
			val holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(i)) as? ViewHolder
				?: continue
			val position = holder.bindingAdapterPosition
			if (position == RecyclerView.NO_POSITION) continue
			holder.boundIndex = position
			holder.boundCount = totalCount
			holder.setPosition(position, currentIndex, isPaused)
			holder.isDownloaded = songAt(position)
				?.let { downloadedSongs.containsKey(it.id) } ?: false
		}
	}

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
		val composeView = ComposeView(parent.context)
		return ViewHolder(composeView)
	}

	override fun onBindViewHolder(holder: ViewHolder, position: Int) {
		val song = songAt(position) ?: return
		holder.boundIndex = position
		holder.boundCount = totalCount
		holder.setPosition(position, currentIndex, isPaused)
		holder.isDownloaded = downloadedSongs.containsKey(song.id)
		holder.isItemDragging = draggingPosition == position
		holder.view.setContent {
			val liveIndex = holder.boundIndex.takeIf { it != RecyclerView.NO_POSITION } ?: position
			QueueScreenItem(
				index = liveIndex,
				count = holder.boundCount,
				song = song,
				isPlaying = holder.isPlaying,
				isSelected = holder.isSelected,
				isDragging = holder.isItemDragging,
				onDrag = {
					onDragStateChanged(true)
					touchHelper?.startDrag(holder)
				},
				onClick = {
					holder.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }
						?.let(onPlay)
				},
				onRemove = {
					holder.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }
						?.let(onRemove)
				},
				isDownloaded = holder.isDownloaded
			)
		}
	}

	class ViewHolder(val view: ComposeView) : RecyclerView.ViewHolder(view) {
		var boundIndex by mutableIntStateOf(RecyclerView.NO_POSITION)
		var boundCount by mutableIntStateOf(0)
		var isSelected by mutableStateOf(false)
		var isPlaying by mutableStateOf(false)
		var isDownloaded by mutableStateOf(false)
		var isItemDragging by mutableStateOf(false)

		fun setPosition(position: Int, currentIndex: Int, isPaused: Boolean) {
			boundIndex = position
			isSelected = position == currentIndex
			isPlaying = position == currentIndex && !isPaused
		}
	}

	private companion object {
		val QueueSongDiff = object : DiffUtil.ItemCallback<QueueSong>() {
			// ids can repeat in the queue, so identity is the whole row
			override fun areItemsTheSame(oldItem: QueueSong, newItem: QueueSong) =
				oldItem == newItem

			override fun areContentsTheSame(oldItem: QueueSong, newItem: QueueSong) =
				oldItem == newItem
		}
	}
}

@Composable
private fun QueueInfoText(
	player: PlayerRepository,
	queue: List<QueueSong>,
	currentIndex: Int
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val queueInfoType = preferenceManager.queueInfoType

	val songCountText = when (queueInfoType) {
		QueueInfoType.Full -> pluralStringResource(R.plurals.count_songs, queue.size, queue.size)
		QueueInfoType.Remaining -> pluralStringResource(
			R.plurals.count_remaining_songs,
			queue.size - currentIndex,
			queue.size - currentIndex
		)
	}
	val totalMillis = remember(queue) {
		queue.sumOf { it.duration.inWholeMilliseconds } // ms because precision
	}
	// duration of all songs that are before the current index
	val pastMillis = remember(queue, currentIndex) {
		queue.take(currentIndex.coerceIn(0, queue.size))
			.sumOf { it.duration.inWholeMilliseconds }
	}
	val currentTrackMillis = remember(queue, currentIndex) {
		queue.getOrNull(currentIndex)?.duration?.inWholeMilliseconds ?: 0L
	}

	val elapsedMillis by remember(player, currentTrackMillis) {
		player.uiState.map {
			(it.progress * currentTrackMillis).toLong() / 1000 * 1000
		}.distinctUntilChanged()
	}.collectAsStateWithLifecycle(
		initialValue = 0
	)
	val durationText = remember(
		queueInfoType,
		totalMillis,
		pastMillis,
		elapsedMillis
	) {
		var remainingMillis = totalMillis

		if (queueInfoType == QueueInfoType.Remaining) {
			// deduct previous durations plus current elapsed duration
			remainingMillis -= pastMillis + elapsedMillis

			// wow, that's confusing as shit for some reason
		}

		// then we format manually because Duration.toString() doesn't let u disable decimals
		val totalSeconds = remainingMillis.milliseconds.inWholeSeconds
		val hours = totalSeconds / 3600
		val minutes = (totalSeconds % 3600) / 60
		val seconds = totalSeconds % 60

		buildString {
			if (hours > 0) append("${hours}h ")
			if (minutes > 0 || hours > 0) append("${minutes}m ")
			append("${seconds}s")
		}
	}
	val formattedDurationText = when (queueInfoType) {
		QueueInfoType.Full -> durationText
		QueueInfoType.Remaining -> stringResource(R.string.info_duration_left, durationText)
	}

	Column {
		Text(
			text = songCountText,
			style = MaterialTheme.typography.titleMedium,
			fontWeight = FontWeight.SemiBold,
			fontFamily = defaultFont(round = 100f),
			color = MaterialTheme.colorScheme.onSurfaceVariant,
			textAlign = TextAlign.Start,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)
		Text(
			text = formattedDurationText,
			style = MaterialTheme.typography.titleSmall,
			fontWeight = FontWeight.SemiBold,
			fontFamily = defaultFont(round = 100f),
			color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
			textAlign = TextAlign.Start,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis
		)
	}
}
