/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.model


internal sealed interface DragMode {
	data object None : DragMode
	data object Move : DragMode
	data class Handle(val handle: DragHandle) : DragMode
}
