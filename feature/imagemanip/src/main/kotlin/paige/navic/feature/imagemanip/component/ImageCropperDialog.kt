/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.feature.imagemanip.component

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import paige.navic.feature.imagemanip.R
import paige.navic.feature.imagemanip.controller.CropController
import paige.navic.feature.imagemanip.controller.rememberCropController
import paige.navic.feature.imagemanip.model.CropDefaults
import paige.navic.feature.imagemanip.model.CropShape
import paige.navic.feature.imagemanip.model.CropStateAction
import paige.navic.icons.Icons
import paige.navic.icons.outlined.Check
import paige.navic.icons.outlined.Close

@Composable
fun ImageCropperDialog(
	cropController: CropController,
	onShapeChanged: (CropShape) -> Unit,
	onConfirm: () -> Unit,
	onDismissRequest: () -> Unit
) {
	val windowShape = MaterialTheme.shapes.extraLargeIncreased.copy(
		bottomStart = CornerSize(0.dp),
		bottomEnd = CornerSize(0.dp)
	)

	Dialog(
		onDismissRequest = onDismissRequest,
		properties = DialogProperties(
			blurBehindRadius = 32.dp,
			dismissOnClickOutside = false,
			usePlatformDefaultWidth = false,
			decorFitsSystemWindows = false,
			windowShape = windowShape
		)
	) {
		Surface(
			modifier = Modifier
				.statusBarsPadding()
				.displayCutoutPadding(),
			shape = windowShape
		) {
			Scaffold(
				topBar = {
					CenterAlignedTopAppBar(
						contentPadding = PaddingValues(12.dp),
						title = { Text(stringResource(R.string.imagemanip_crop_title)) },
						navigationIcon = {
							FilledIconButton(
								onClick = onDismissRequest,
								colors = IconButtonDefaults.filledIconButtonColors(
									containerColor = MaterialTheme.colorScheme.surfaceContainer,
									contentColor = MaterialTheme.colorScheme.onSurfaceVariant
								),
								modifier = Modifier.size(
									IconButtonDefaults.mediumContainerSize(
										IconButtonDefaults.IconButtonWidthOption.Wide
									)
								)
							) {
								Icon(
									imageVector = Icons.Outlined.Close,
									contentDescription = null // TODO
								)
							}
						},
						actions = {
							FilledIconButton(
								onClick = onConfirm,
								modifier = Modifier.size(
									IconButtonDefaults.mediumContainerSize(
										IconButtonDefaults.IconButtonWidthOption.Wide
									)
								)
							) {
								Icon(
									imageVector = Icons.Outlined.Check,
									contentDescription = null // TODO
								)
							}
						}
					)
				},
				bottomBar = {
					ImageCropperActions(
						modifier = Modifier.navigationBarsPadding(),
						onReset = { cropController.emitAction(CropStateAction.Reset) },
						selectedShape = cropController.cropOptions.cropShape,
						onShapeChanged = onShapeChanged
					)
				}
			) { innerPadding ->
				ImageCropper(
					modifier = Modifier.padding(innerPadding),
					cropController = cropController
				)
			}
		}
	}
}

private fun createGradientBitmap(
	size: Size = Size(100f, 100f)
): ImageBitmap {
	val bitmap = ImageBitmap(size.width.toInt(), size.height.toInt())

	Canvas(bitmap).drawRect(
		rect = Rect(Offset.Zero, size),
		paint = Paint().apply {
			this.shader = LinearGradientShader(
				colors = listOf(Color.Red, Color.Blue),
				from = Offset.Zero,
				to = Offset(size.width, size.height),
			)
		}
	)

	return bitmap
}

@Preview(showSystemUi = true)
@Composable
private fun ImageCropperDialogPreview() {
	val bitmap = remember { createGradientBitmap().asAndroidBitmap() }
	var cropShape by remember { mutableStateOf<CropShape>(CropShape.AspectRatio(1f)) }
	val cropOptions = remember(cropShape) {
		CropDefaults.cropOptions(cropShape)
	}
	val cropController = rememberCropController(
		bitmap = bitmap,
		cropOptions = cropOptions
	)
	ImageCropperDialog(
		cropController = cropController,
		onShapeChanged = { cropShape = it },
		onDismissRequest = {},
		onConfirm = {}
	)
}
