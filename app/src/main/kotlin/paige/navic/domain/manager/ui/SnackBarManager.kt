/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.manager.ui

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import paige.navic.R
import paige.navic.domain.model.snackbars.SnackBarEvent
import paige.navic.util.rebirth
import kotlin.coroutines.cancellation.CancellationException

class SnackBarManager(
	val context: Context
) {
	private val _events = MutableSharedFlow<SnackBarEvent>()
	val events: SharedFlow<SnackBarEvent> = _events.asSharedFlow()

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

	fun notify(@StringRes resource: Int, vararg args: Any) {
		scope.launch {
			_events.emit(SnackBarEvent.Actionable(resource, args.toList()))
		}
	}

	fun notifyAddedToQueue() = notify(R.string.notice_added_to_queue)
	fun notifyPlayNext() = notify(R.string.notice_play_next)

	fun notifyWithAction(
		@StringRes resource: Int,
		@StringRes actionLabelRes: Int,
		onAction: (Context) -> Unit,
		vararg args: Any
	) {
		scope.launch {
			_events.emit(
				SnackBarEvent.Actionable(
					resource = resource,
					args = args.toList(),
					actionLabelRes = actionLabelRes,
					onAction = onAction
				)
			)
		}
	}

	fun notifyError(
		error: Exception
	) {
		if (error is CancellationException) return // doesn't really matter

		scope.launch {
			_events.emit(
				SnackBarEvent.Error (
					error
				)
			)
		}
	}

	fun notifyRestartRequired() {
		notifyWithAction(
			resource = R.string.notice_restart_required,
			actionLabelRes = R.string.action_restart,
			onAction = { context.rebirth() }
		)
	}
}
