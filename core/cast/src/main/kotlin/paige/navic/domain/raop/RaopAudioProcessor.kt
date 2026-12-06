/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.raop

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

@UnstableApi
internal class RaopAudioProcessor(
	private val targetFormat: () -> AudioProcessor.AudioFormat,
	private val listener: Listener
) : BaseAudioProcessor() {
	interface Listener {
		fun onFormatChanged(format: AudioProcessor.AudioFormat)
		fun onAudioData(format: AudioProcessor.AudioFormat, data: ByteBuffer)
	}

	private var inputPosition = 0.0
	private var inputPositionOffset = 0.0
	private var previousFrame: FloatArray? = null

	override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
		if (inputAudioFormat.encoding !in PCM_ENCODINGS ||
			inputAudioFormat.channelCount !in 1..8 ||
			inputAudioFormat.sampleRate !in 8_000..192_000
		) {
			throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
		}
		val target = targetFormat()
		if (target.sampleRate !in 8_000..192_000 || target.channelCount !in 1..2) {
			throw AudioProcessor.UnhandledAudioFormatException("Unsupported RAOP output:", target)
		}
		val output = AudioProcessor.AudioFormat(
			target.sampleRate,
			target.channelCount,
			C.ENCODING_PCM_16BIT
		)
		inputPositionOffset =
			(inputAudioFormat.sampleRate - output.sampleRate).coerceAtLeast(0).toDouble()
		listener.onFormatChanged(output)
		return output
	}

	override fun queueInput(inputBuffer: ByteBuffer) {
		val input = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
		val frames = input.remaining() / inputAudioFormat.bytesPerFrame
		val outputRate = outputAudioFormat.sampleRate.toDouble()
		val inputRate = inputAudioFormat.sampleRate.toDouble()
		val estimatedFrames = ((frames + 1) * outputRate / inputRate).toInt() + 2
		val output = replaceOutputBuffer(estimatedFrames * outputAudioFormat.bytesPerFrame)
			.order(ByteOrder.LITTLE_ENDIAN)
		val sample = FloatArray(inputAudioFormat.channelCount)
		val mapped = FloatArray(outputAudioFormat.channelCount)

		repeat(frames) {
			readFrame(input, sample)
			mapChannels(sample, mapped)
			val prior = previousFrame
			inputPosition += outputRate
			while (inputPosition >= inputRate) {
				val overshoot = inputPosition - inputRate
				val fraction = if (prior == null) 1f else (1.0 - overshoot / outputRate).toFloat()
					.coerceIn(0f, 1f)
				for (channel in mapped.indices) {
					val value = if (prior == null) mapped[channel] else {
						prior[channel] + (mapped[channel] - prior[channel]) * fraction
					}
					output.putShort(
						(value.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort()
					)
				}
				inputPosition -= inputRate
			}
			if (prior == null) {
				previousFrame = mapped.copyOf()
			} else {
				mapped.copyInto(prior)
			}
		}
		inputBuffer.position(inputBuffer.limit())
		output.flip()
		if (output.hasRemaining()) listener.onAudioData(
			outputAudioFormat,
			output.asReadOnlyBuffer()
		)
	}

	override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
		inputPosition = inputPositionOffset
		previousFrame = null
	}

	override fun onReset() {
		inputPosition = 0.0
		inputPositionOffset = 0.0
		previousFrame = null
	}

	private fun readFrame(input: ByteBuffer, samples: FloatArray) {
		for (channel in samples.indices) {
			samples[channel] = when (inputAudioFormat.encoding) {
				C.ENCODING_PCM_8BIT -> ((input.get().toInt() and 0xff) - 128) / 128f
				C.ENCODING_PCM_16BIT -> input.short / 32768f
				C.ENCODING_PCM_24BIT -> {
					val value = (input.get().toInt() and 0xff) or
						((input.get().toInt() and 0xff) shl 8) or
						((input.get().toInt() and 0xff) shl 16)
					(if (value and 0x800000 != 0) value or -0x1000000 else value) / 8388608f
				}

				C.ENCODING_PCM_32BIT -> input.int / 2147483648f
				C.ENCODING_PCM_FLOAT -> input.float
				else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
			}
		}
	}

	private fun mapChannels(input: FloatArray, output: FloatArray) {
		if (output.size == 1) {
			output[0] = input.average().toFloat()
		} else if (input.size == 1) {
			output[0] = input[0]
			output[1] = input[0]
		} else {
			output[0] = input[0]
			output[1] = input[1]
		}
	}

	private companion object {
		val PCM_ENCODINGS = setOf(
			C.ENCODING_PCM_8BIT,
			C.ENCODING_PCM_16BIT,
			C.ENCODING_PCM_24BIT,
			C.ENCODING_PCM_32BIT,
			C.ENCODING_PCM_FLOAT
		)
	}
}
