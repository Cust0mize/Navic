/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.ui.screen.library.dialog

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LibraryDialogViewModel : ViewModel() {
	private val _dialog = MutableStateFlow<LibraryDialog?>(null)
	val dialog: StateFlow<LibraryDialog?> = _dialog.asStateFlow()

	fun show(dialog: LibraryDialog) {
		_dialog.value = dialog
	}

	fun dismiss() {
		_dialog.value = null
	}
}
