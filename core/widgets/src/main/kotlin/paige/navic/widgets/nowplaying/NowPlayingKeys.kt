/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.widgets.nowplaying

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

object NowPlayingKeys {
	val isLoading = booleanPreferencesKey("is_loading")
	val isPlaying = booleanPreferencesKey("is_playing")
	val titleKey = stringPreferencesKey("title")
	val artistKey = stringPreferencesKey("artist")
	val artUrlKey = stringPreferencesKey("art_url")
}
