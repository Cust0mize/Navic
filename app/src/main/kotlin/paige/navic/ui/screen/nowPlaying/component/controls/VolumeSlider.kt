/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Largely taken from com/android/systemui/volume/dialog/sliders/ui/compose/VolumeDialogSliderTrack.kt

package paige.navic.ui.screen.nowPlaying.component.controls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirst
import paige.navic.icons.Icons
import paige.navic.icons.outlined.VolumeOff
import paige.navic.icons.outlined.VolumeUp
import kotlin.math.min

@Composable
fun VolumeSlider(
	state: SliderState,
	onValueChange: (Float) -> Unit
) {
	val interactionSource = remember { MutableInteractionSource() }

	Slider(
		state = state,
		onValueChange = onValueChange,
		interactionSource = interactionSource,
		track = {
			VolumeSliderTrack(
				sliderState = state,
				isEnabled = true,
				activeTrackEndIcon = { iconsState ->
					VolumeSliderIcon(
						icon = { Icon(Icons.Outlined.VolumeUp, null) },
						isVisible = !iconsState.isInactiveTrackEndIconVisible
					)
				},
				inactiveTrackEndIcon = { iconsState ->
					val icon =
						if (state.value == 0f) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp
					VolumeSliderIcon(
						icon = { Icon(icon, null) },
						isVisible = iconsState.isInactiveTrackEndIconVisible
					)
				}
			)
		},
	)
}

@Composable
fun VolumeSliderTrack(
	sliderState: SliderState,
	isEnabled: Boolean,
	modifier: Modifier = Modifier,
	colors: SliderColors = SliderDefaults.colors(),
	thumbTrackGapSize: Dp = 6.dp,
	trackCornerSize: Dp = 12.dp,
	trackInsideCornerSize: Dp = 2.dp,
	trackSize: Dp = 40.dp,
	isVertical: Boolean = false,
	activeTrackStartIcon: (@Composable BoxScope.(iconsState: SliderIconsState) -> Unit)? = null,
	activeTrackEndIcon: (@Composable BoxScope.(iconsState: SliderIconsState) -> Unit)? = null,
	inactiveTrackStartIcon: (@Composable BoxScope.(iconsState: SliderIconsState) -> Unit)? = null,
	inactiveTrackEndIcon: (@Composable BoxScope.(iconsState: SliderIconsState) -> Unit)? = null,
) {
	val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
	val measurePolicy =
		remember(sliderState, isRtl, isVertical, thumbTrackGapSize) {
			TrackMeasurePolicy(
				sliderState = sliderState,
				shouldMirrorIcons = !isVertical && isRtl || isVertical,
				isVertical = isVertical,
				gapSize = thumbTrackGapSize,
			)
		}
	Layout(
		measurePolicy = measurePolicy,
		content = {
			SliderDefaults.Track(
				sliderState = sliderState,
				colors = colors,
				enabled = isEnabled,
				trackCornerSize = trackCornerSize,
				trackInsideCornerSize = trackInsideCornerSize,
				drawStopIndicator = null,
				thumbTrackGapSize = thumbTrackGapSize,
				drawTick = { _, _ -> },
				modifier =
					Modifier.then(
						if (isVertical) {
							Modifier.width(trackSize)
						} else {
							Modifier.height(trackSize)
						}
					)
						.layoutId(Contents.Track),
			)

			TrackIcon(
				icon = activeTrackStartIcon,
				contents = Contents.Active.TrackStartIcon,
				isEnabled = isEnabled,
				colors = colors,
				trackMeasurePolicy = measurePolicy,
			)
			TrackIcon(
				icon = activeTrackEndIcon,
				contents = Contents.Active.TrackEndIcon,
				isEnabled = isEnabled,
				colors = colors,
				trackMeasurePolicy = measurePolicy,
			)
			TrackIcon(
				icon = inactiveTrackStartIcon,
				contents = Contents.Inactive.TrackStartIcon,
				isEnabled = isEnabled,
				colors = colors,
				trackMeasurePolicy = measurePolicy,
			)
			TrackIcon(
				icon = inactiveTrackEndIcon,
				contents = Contents.Inactive.TrackEndIcon,
				isEnabled = isEnabled,
				colors = colors,
				trackMeasurePolicy = measurePolicy,
			)
		},
		modifier = modifier,
	)
}

@Composable
fun VolumeSliderIcon(
	icon: @Composable BoxScope.() -> Unit,
	isVisible: Boolean,
	modifier: Modifier = Modifier,
) {
	var previousIsVisible: Boolean? by remember { mutableStateOf(null) }
	Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxSize()) {
		AnimatedVisibility(
			visible = isVisible,
			enter =
				fadeIn(
					animationSpec =
						if (previousIsVisible == null) {
							snap()
						} else {
							tween(delayMillis = 33, durationMillis = 100)
						}
				),
			exit =
				fadeOut(
					animationSpec =
						if (previousIsVisible == null) {
							snap()
						} else {
							tween(durationMillis = 50)
						}
				),
		) {
			icon()
		}
	}

	previousIsVisible = isVisible
}

@Composable
private fun TrackIcon(
	icon: (@Composable BoxScope.(sliderIconsState: SliderIconsState) -> Unit)?,
	isEnabled: Boolean,
	contents: Contents,
	trackMeasurePolicy: TrackMeasurePolicy,
	colors: SliderColors,
	modifier: Modifier = Modifier,
) {
	icon ?: return
	/*
	ignore icons mirroring for the rtl layouts here because icons positioning is handled by the
	TrackMeasurePolicy. It ensures that active icons are always above the active track and the
	same for inactive
	*/
	val iconColor =
		when (contents) {
			is Contents.Inactive ->
				if (isEnabled) {
					colors.inactiveTickColor
				} else {
					colors.disabledInactiveTickColor
				}
			is Contents.Active ->
				if (isEnabled) {
					colors.activeTickColor
				} else {
					colors.disabledActiveTickColor
				}
			is Contents.Track -> {
				error("$contents is unsupported by the TrackIcon")
			}
		}
	Box(modifier = modifier.layoutId(contents).fillMaxSize()) {
		if (trackMeasurePolicy.isVisible(contents) != null) {
			CompositionLocalProvider(LocalContentColor provides iconColor) {
				icon(trackMeasurePolicy)
			}
		}
	}
}

private class TrackMeasurePolicy(
	private val sliderState: SliderState,
	private val shouldMirrorIcons: Boolean,
	private val gapSize: Dp,
	private val isVertical: Boolean,
) : MeasurePolicy, SliderIconsState {

	private val isVisible: Map<Contents, MutableState<Boolean?>> =
		mutableMapOf(
			Contents.Active.TrackStartIcon to mutableStateOf(null),
			Contents.Active.TrackEndIcon to mutableStateOf(null),
			Contents.Inactive.TrackStartIcon to mutableStateOf(null),
			Contents.Inactive.TrackEndIcon to mutableStateOf(null),
		)

	fun isVisible(contents: Contents): Boolean? = isVisible.getValue(contents.resolve()).value

	override val isActiveTrackStartIconVisible: Boolean
		get() = isVisible(Contents.Active.TrackStartIcon)!!

	override val isActiveTrackEndIconVisible: Boolean
		get() = isVisible(Contents.Active.TrackEndIcon)!!

	override val isInactiveTrackStartIconVisible: Boolean
		get() = isVisible(Contents.Inactive.TrackStartIcon)!!

	override val isInactiveTrackEndIconVisible: Boolean
		get() = isVisible(Contents.Inactive.TrackEndIcon)!!

	override fun MeasureScope.measure(
		measurables: List<Measurable>,
		constraints: Constraints,
	): MeasureResult {
		val track = measurables.fastFirst { it.layoutId == Contents.Track }.measure(constraints)

		val iconSize = min(track.width, track.height)
		val iconConstraints = constraints.copy(maxWidth = iconSize, maxHeight = iconSize)

		val components = buildMap {
			put(Contents.Track, track)
			for (measurable in measurables) {
				// don't measure track a second time
				if (measurable.layoutId != Contents.Track) {
					put(
						(measurable.layoutId as Contents).resolve(),
						measurable.measure(iconConstraints),
					)
				}
			}
		}

		return layout(track.width, track.height) {
			val gapSizePx = gapSize.roundToPx()
			val coercedValueAsFraction =
				if (shouldMirrorIcons) {
					1 - sliderState.coercedValueAsFraction
				} else {
					sliderState.coercedValueAsFraction
				}
			for (iconLayoutId in components.keys) {
				val iconPlaceable = components.getValue(iconLayoutId)
				if (isVertical) {
					iconPlaceable.place(
						0,
						iconLayoutId.calculatePosition(
							placeableDimension = iconPlaceable.height,
							containerDimension = track.height,
							gapSize = gapSizePx,
							coercedValueAsFraction = coercedValueAsFraction,
						),
					)
				} else {
					iconPlaceable.place(
						iconLayoutId.calculatePosition(
							placeableDimension = iconPlaceable.width,
							containerDimension = track.width,
							gapSize = gapSizePx,
							coercedValueAsFraction = coercedValueAsFraction,
						),
						0,
					)
				}

				// isVisible is only relevant for the icons
				if (iconLayoutId != Contents.Track) {
					val isIconVisible =
						iconLayoutId.isVisible(
							placeableDimension =
								if (isVertical) iconPlaceable.height else iconPlaceable.width,
							containerDimension = if (isVertical) track.height else track.width,
							gapSize = gapSizePx,
							coercedValueAsFraction = coercedValueAsFraction,
						)
					isVisible.getValue(iconLayoutId).value = isIconVisible
				}
			}
		}
	}

	private fun Contents.resolve(): Contents {
		return if (shouldMirrorIcons) {
			mirrored
		} else {
			this
		}
	}
}

private sealed interface Contents {

	data object Track : Contents {

		override val mirrored: Contents
			get() = error("unsupported for Track")

		override fun calculatePosition(
			placeableDimension: Int,
			containerDimension: Int,
			gapSize: Int,
			coercedValueAsFraction: Float,
		): Int = 0

		override fun isVisible(
			placeableDimension: Int,
			containerDimension: Int,
			gapSize: Int,
			coercedValueAsFraction: Float,
		): Boolean = true
	}

	interface Active : Contents {

		override fun isVisible(
			placeableDimension: Int,
			containerDimension: Int,
			gapSize: Int,
			coercedValueAsFraction: Float,
		): Boolean =
			(containerDimension * coercedValueAsFraction - gapSize).toInt() > placeableDimension

		data object TrackStartIcon : Active {

			override val mirrored: Contents
				get() = Inactive.TrackEndIcon

			override fun calculatePosition(
				placeableDimension: Int,
				containerDimension: Int,
				gapSize: Int,
				coercedValueAsFraction: Float,
			): Int = 0
		}

		data object TrackEndIcon : Active {

			override val mirrored: Contents
				get() = Inactive.TrackStartIcon

			override fun calculatePosition(
				placeableDimension: Int,
				containerDimension: Int,
				gapSize: Int,
				coercedValueAsFraction: Float,
			): Int =
				(containerDimension * coercedValueAsFraction - placeableDimension - gapSize).toInt()
		}
	}

	interface Inactive : Contents {

		override fun isVisible(
			placeableDimension: Int,
			containerDimension: Int,
			gapSize: Int,
			coercedValueAsFraction: Float,
		): Boolean =
			containerDimension - (containerDimension * coercedValueAsFraction + gapSize) >
				placeableDimension

		data object TrackStartIcon : Inactive {

			override val mirrored: Contents
				get() = Active.TrackEndIcon

			override fun calculatePosition(
				placeableDimension: Int,
				containerDimension: Int,
				gapSize: Int,
				coercedValueAsFraction: Float,
			): Int = (containerDimension * coercedValueAsFraction + gapSize).toInt()
		}

		data object TrackEndIcon : Inactive {

			override val mirrored: Contents
				get() = Active.TrackStartIcon

			override fun calculatePosition(
				placeableDimension: Int,
				containerDimension: Int,
				gapSize: Int,
				coercedValueAsFraction: Float,
			): Int = containerDimension - placeableDimension
		}
	}

	fun calculatePosition(
		placeableDimension: Int,
		containerDimension: Int,
		gapSize: Int,
		coercedValueAsFraction: Float,
	): Int

	fun isVisible(
		placeableDimension: Int,
		containerDimension: Int,
		gapSize: Int,
		coercedValueAsFraction: Float,
	): Boolean

	/**
	 * [Contents] that is visually on the opposite side of the current one on the slider. This is
	 * handy when dealing with the rtl layouts
	 */
	val mirrored: Contents
}

/** Provides visibility state for each of the Slider's icons. */
interface SliderIconsState {
	val isActiveTrackStartIconVisible: Boolean
	val isActiveTrackEndIconVisible: Boolean
	val isInactiveTrackStartIconVisible: Boolean
	val isInactiveTrackEndIconVisible: Boolean
}
