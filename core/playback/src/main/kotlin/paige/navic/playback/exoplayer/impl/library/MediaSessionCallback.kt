/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.playback.exoplayer.impl.library

import android.os.Bundle
import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withContext
import paige.navic.domain.repository.PlayerStateRepository
import paige.navic.domain.repository.QueueRepository
import paige.navic.playback.exoplayer.ExoStateHolder.Companion.COMMAND_REPEAT
import paige.navic.playback.exoplayer.ExoStateHolder.Companion.COMMAND_SHUFFLE
import paige.navic.playback.exoplayer.RoutingPlayer
import paige.navic.playback.exoplayer.impl.BetterShuffleOrder
import paige.navic.playback.exoplayer.toMediaItem

@OptIn(UnstableApi::class)
internal class MediaSessionCallback(
	private val context: Context,
	private val stateRepository: PlayerStateRepository,
	private val queueRepository: QueueRepository,
	private val instance: Player,
	private val library: MediaLibraryBrowser,
) : MediaLibraryService.MediaLibrarySession.Callback {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val playbackDispatcher = Handler(instance.applicationLooper).asCoroutineDispatcher()

	fun release() {
		scope.cancel()
	}

	companion object {
		// commands
		const val SHUFFLE_ORDER_KEY = "shuffle_order"
	}

	override fun onConnect(
		session: MediaSession,
		controller: MediaSession.ControllerInfo
	): MediaSession.ConnectionResult {
		val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
			.buildUpon()
			.apply {
				add(SessionCommand(COMMAND_SHUFFLE, Bundle.EMPTY))
				add(SessionCommand(COMMAND_REPEAT, Bundle.EMPTY))
			}
			.build()

		return MediaSession.ConnectionResult.accept(
			sessionCommands,
			MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
		)
	}

	override fun onPlaybackResumption(
		mediaSession: MediaSession,
		controller: MediaSession.ControllerInfo,
		isForPlayback: Boolean
	): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
		val (currentItems, currentIndex, currentPosition) = withContext(playbackDispatcher) {
			val count = instance.mediaItemCount
			if (count > 0) {
				Triple(
					(0 until count).map { instance.getMediaItemAt(it) },
					instance.currentMediaItemIndex,
					instance.currentPosition
				)
			} else {
				Triple(emptyList(), -1, 0L)
			}
		}

		if (currentItems.isNotEmpty()) {
			val safeIndex = currentIndex.coerceIn(0, currentItems.size - 1)
			MediaSession.MediaItemsWithStartPosition(
				currentItems,
				safeIndex,
				currentPosition.coerceAtLeast(0L)
			)
		} else {
			val saved = stateRepository.getSavedState()
			val restored = queueRepository.loadRemapped(currentIndex = saved.currentIndex)
			val queue = queueRepository.state.value.songs
			val items = withContext(Dispatchers.Default) {
				queue.map { it.toMediaItem(context) }
			}
			val index = restored.currentIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
			val durationMs = queue.getOrNull(index)?.duration?.inWholeMilliseconds ?: 0L
			val positionMs = if (durationMs > 0) {
				(saved.progress * durationMs).toLong().coerceIn(0L, durationMs)
			} else {
				0L
			}

			MediaSession.MediaItemsWithStartPosition(
				items,
				index,
				positionMs
			)
		}
	}

	override fun onCustomCommand(
		session: MediaSession,
		controller: MediaSession.ControllerInfo,
		customCommand: SessionCommand,
		args: Bundle
	): ListenableFuture<SessionResult> {
		val resultExtras = Bundle()

		when (customCommand.customAction) {
			COMMAND_SHUFFLE -> {
				val order = args.getIntArray(SHUFFLE_ORDER_KEY)
				if (order == null) {
					// no order means the notification button, toggle the mode
					instance.shuffleModeEnabled = !instance.shuffleModeEnabled
				} else if (order.size == instance.mediaItemCount) {
					when (val player = instance) {
						is ExoPlayer -> player.shuffleOrder = BetterShuffleOrder(order)
						is RoutingPlayer -> player.localPlayer.shuffleOrder =
							BetterShuffleOrder(order)
					}
				}
			}

			COMMAND_REPEAT -> {
				instance.repeatMode = when (instance.repeatMode) {
					Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
					Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
					else -> Player.REPEAT_MODE_OFF
				}
			}
		}

		return Futures.immediateFuture(
			SessionResult(
				SessionResult.RESULT_SUCCESS,
				resultExtras
			)
		)
	}

	override fun onGetLibraryRoot(
		session: MediaLibraryService.MediaLibrarySession,
		browser: MediaSession.ControllerInfo,
		params: MediaLibraryService.LibraryParams?
	): ListenableFuture<LibraryResult<MediaItem>> =
		scope.future {
			LibraryResult.ofItem(library.getItem(MediaLibraryBrowser.ROOT_ID)!!, params)
		}

	override fun onGetItem(
		session: MediaLibraryService.MediaLibrarySession,
		browser: MediaSession.ControllerInfo,
		mediaId: String
	): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
		library.getItem(mediaId)?.let { LibraryResult.ofItem(it, null) }
			?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
	}

	override fun onGetChildren(
		session: MediaLibraryService.MediaLibrarySession,
		browser: MediaSession.ControllerInfo,
		parentId: String,
		page: Int,
		pageSize: Int,
		params: MediaLibraryService.LibraryParams?
	): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
		if (page > 0) {
			Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
		} else {
			scope.future {
				LibraryResult.ofItemList(
					library.getChildren(parentId, pageSize),
					params
				)
			}
		}

	override fun onAddMediaItems(
		mediaSession: MediaSession,
		controller: MediaSession.ControllerInfo,
		mediaItems: List<MediaItem>
	): ListenableFuture<List<MediaItem>> {
		return if (controller.isAndroidAuto()) {
			scope.future {
				mediaItems.firstOrNull()
					?.let { library.expand(it.mediaId) }
					.orEmpty()
			}
		} else {
			super.onAddMediaItems(mediaSession, controller, mediaItems)
		}
	}

	override fun onSetMediaItems(
		mediaSession: MediaSession,
		controller: MediaSession.ControllerInfo,
		mediaItems: List<MediaItem>,
		startIndex: Int,
		startPositionMs: Long
	): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
		if (!controller.isAndroidAuto() || mediaItems.isEmpty()) {
			return super.onSetMediaItems(
				mediaSession,
				controller,
				mediaItems,
				startIndex,
				startPositionMs
			)
		}

		return scope.future {
			val requestedItem = mediaItems.first()
			val expandedItems = library.expand(requestedItem.mediaId)

			if (expandedItems.isNotEmpty()) {
				val requestedSongId = requestedItem.mediaId.substringAfterLast(":")
				val expandedIndex = expandedItems.indexOfFirst {
					it.mediaId == requestedSongId || it.mediaId.substringAfterLast(":") == requestedSongId
				}
				MediaSession.MediaItemsWithStartPosition(
					expandedItems,
					expandedIndex.takeIf { it >= 0 } ?: startIndex,
					startPositionMs
				)
			} else {
				val (currentItems, currentIndex, currentPosition) = withContext(playbackDispatcher) {
					val count = instance.mediaItemCount
					if (count > 0) {
						Triple(
							(0 until count).map { instance.getMediaItemAt(it) },
							instance.currentMediaItemIndex,
							instance.currentPosition
						)
					} else {
						Triple(emptyList(), -1, 0L)
					}
				}

				if (currentItems.isNotEmpty()) {
					val safeIndex = currentIndex.coerceIn(0, currentItems.size - 1)
					MediaSession.MediaItemsWithStartPosition(
						currentItems,
						safeIndex,
						currentPosition.coerceAtLeast(0L)
					)
				} else {
					val saved = stateRepository.getSavedState()
					val restored = queueRepository.loadRemapped(currentIndex = saved.currentIndex)
					val queue = queueRepository.state.value.songs
					if (queue.isNotEmpty()) {
						val savedItems = withContext(Dispatchers.Default) {
							queue.map { it.toMediaItem(context) }
						}
						val savedIndex = restored.currentIndex.coerceIn(0, (savedItems.size - 1).coerceAtLeast(0))
						val durationMs = queue.getOrNull(savedIndex)?.duration?.inWholeMilliseconds ?: 0L
						val savedPosition = if (durationMs > 0) {
							(saved.progress * durationMs).toLong().coerceIn(0L, durationMs)
						} else {
							0L
						}
						MediaSession.MediaItemsWithStartPosition(
							savedItems,
							savedIndex,
							savedPosition
						)
					} else {
						val future = withContext(playbackDispatcher) {
							super.onSetMediaItems(
								mediaSession,
								controller,
								mediaItems,
								startIndex,
								startPositionMs
							)
						}
						withContext(Dispatchers.IO) {
							future.get()
						}
					}
				}
			}
		}
	}

	override fun onSearch(
		session: MediaLibraryService.MediaLibrarySession,
		browser: MediaSession.ControllerInfo,
		query: String,
		params: MediaLibraryService.LibraryParams?
	): ListenableFuture<LibraryResult<Void>> = scope.future {
		val count = library.searchCount(query)
		session.notifySearchResultChanged(browser, query, count, params)
		LibraryResult.ofVoid()
	}

	override fun onGetSearchResult(
		session: MediaLibraryService.MediaLibrarySession,
		browser: MediaSession.ControllerInfo,
		query: String,
		page: Int,
		pageSize: Int,
		params: MediaLibraryService.LibraryParams?
	): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
		if (page > 0) {
			Futures.immediateFuture(
				LibraryResult.ofItemList(
					ImmutableList.of(), params
				)
			)
		} else {
			scope.future {
				LibraryResult.ofItemList(
					library.search(query, pageSize),
					params
				)
			}
		}

	private fun MediaSession.ControllerInfo.isAndroidAuto(): Boolean =
		packageName == "com.google.android.projection.gearhead" ||
			packageName == "com.google.android.car.media" ||
			packageName.contains("gearhead") ||
			packageName.contains("car.media")
}
