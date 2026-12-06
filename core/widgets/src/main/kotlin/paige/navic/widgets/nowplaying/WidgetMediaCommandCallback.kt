/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.widgets.nowplaying

import android.content.Context
import android.view.KeyEvent
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import paige.navic.playback.PlayerRepository

class WidgetMediaCommandCallback : ActionCallback, KoinComponent {
	private val player: PlayerRepository by inject()

	override suspend fun onAction(
		context: Context,
		glanceId: GlanceId,
		parameters: ActionParameters
	) {
		when (parameters[KEY_CODE]) {
			KeyEvent.KEYCODE_MEDIA_NEXT -> player.next()
			KeyEvent.KEYCODE_MEDIA_PREVIOUS -> player.previous()
			else -> player.togglePlay()
		}
	}

	companion object {
		val KEY_CODE = ActionParameters.Key<Int>("keyCode")
	}
}
