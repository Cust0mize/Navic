/*
 * Navic - https://codeberg.org/paige/Navic
 * Copyright (c) 2026 paige & contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.domain.airplay

internal object AirPlayPlist {
	fun encode(root: Any?): ByteArray {
		val objects = ArrayList<Node>()
		val interned = HashMap<String, Int>()

		fun flatten(value: Any?): Int = when (value) {
			is String -> interned.getOrPut(value) {
				objects.size.also { objects.add(Node.Text(value)) }
			}

			is Int -> objects.size.also { objects.add(Node.Integer(value.toLong())) }
			is Long -> objects.size.also { objects.add(Node.Integer(value)) }
			is Double -> objects.size.also { objects.add(Node.Real(value)) }
			is java.util.Date -> objects.size.also {
				objects.add(Node.Date(value.time / 1000.0 - APPLE_EPOCH_OFFSET))
			}
			is Boolean -> objects.size.also { objects.add(Node.Flag(value)) }
			is ByteArray -> objects.size.also { objects.add(Node.Blob(value)) }
			is List<*> -> {
				val refs = value.map(::flatten)
				objects.size.also { objects.add(Node.Array(refs)) }
			}

			is Map<*, *> -> {
				val entries = value.entries.map { it.key as String to flatten(it.value) }
				val keys = entries.map {
					interned.getOrPut(it.first) {
						objects.size.also { s ->
							objects.add(Node.Text(it.first))
						}
					}
				}
				objects.size.also { objects.add(Node.Dict(keys, entries.map { it.second })) }
			}

			else -> throw IllegalArgumentException("cannot encode ${value?.javaClass} into a plist")
		}

		val top = flatten(root)
		val out = ArrayList<Byte>(256)
		out.addAll("bplist00".toByteArray().toList())
		val offsets = IntArray(objects.size)
		objects.forEachIndexed { index, node ->
			offsets[index] = out.size
			out.addAll(node.bytes().toList())
		}

		val offsetTableOffset = out.size
		val offsetSize = sizeFor(offsetTableOffset)
		offsets.forEach { out.addAll(bytesFor(it.toLong(), offsetSize).toList()) }

		val trailer = ByteArray(32)
		trailer[6] = offsetSize.toByte()
		trailer[7] = sizeFor(objects.size).toByte()
		writeLong(trailer, 8, objects.size.toLong())
		writeLong(trailer, 16, top.toLong())
		writeLong(trailer, 24, offsetTableOffset.toLong())
		out.addAll(trailer.toList())
		return out.toByteArray()
	}

	private sealed interface Node {
		class Text(val value: String) : Node
		class Integer(val value: Long) : Node
		class Real(val value: Double) : Node
		class Date(val appleSeconds: Double) : Node
		class Flag(val value: Boolean) : Node
		class Blob(val value: ByteArray) : Node
		class Array(val refs: List<Int>) : Node
		class Dict(val keys: List<Int>, val values: List<Int>) : Node
	}

	private fun Node.bytes(): ByteArray = when (this) {
		is Node.Text -> {
			val utf8 = value.toByteArray(Charsets.UTF_8)
			if (utf8.all { it >= 0 }) marker(0x50, utf8.size) + utf8
			else marker(0x60, value.length) + value.toByteArray(Charsets.UTF_16BE)
		}

		is Node.Integer -> {
			val width = widthFor(value)
			byteArrayOf((0x10 or widthCode(value)).toByte()) + bytesFor(value, width)
		}

		is Node.Real -> byteArrayOf(0x23) + bytesFor(
			java.lang.Double.doubleToLongBits(value),
			8
		)

		is Node.Date -> byteArrayOf(0x33) + bytesFor(
			java.lang.Double.doubleToLongBits(appleSeconds),
			8
		)

		is Node.Flag -> byteArrayOf(if (value) 0x09 else 0x08)
		is Node.Blob -> marker(0x40, value.size) + value
		is Node.Array -> {
			val refSize = sizeFor(refs.maxOrNull() ?: 0)
			val out = ArrayList<Byte>()
			out.addAll(marker(0xA0, refs.size).toList())
			refs.forEach { out.addAll(bytesFor(it.toLong(), refSize).toList()) }
			out.toByteArray()
		}

		is Node.Dict -> {
			val refSize = sizeFor(maxOf(keys.maxOrNull() ?: 0, values.maxOrNull() ?: 0))
			val out = ArrayList<Byte>()
			out.addAll(marker(0xD0, keys.size).toList())
			keys.forEach { out.addAll(bytesFor(it.toLong(), refSize).toList()) }
			values.forEach { out.addAll(bytesFor(it.toLong(), refSize).toList()) }
			out.toByteArray()
		}
	}

	private fun widthFor(value: Long): Int = when {
		value in 0..0xff -> 1
		value in 0..0xffff -> 2
		value in 0..0xffff_ffffL -> 4
		else -> 8
	}

	private fun widthCode(value: Long): Int = when (widthFor(value)) {
		1 -> 0x0
		2 -> 0x1
		4 -> 0x2
		else -> 0x3
	}

	private fun marker(type: Int, length: Int): ByteArray = when {
		length < 15 -> byteArrayOf((type or length).toByte())
		length <= 0xff -> byteArrayOf((type or 0x0f).toByte(), 0x10, length.toByte())
		length <= 0xffff -> byteArrayOf((type or 0x0f).toByte(), 0x11) + bytesFor(
			length.toLong(),
			2
		)

		else -> byteArrayOf((type or 0x0f).toByte(), 0x12) + bytesFor(length.toLong(), 4)
	}

	private fun sizeFor(value: Int): Int = when {
		value <= 0xff -> 1
		value <= 0xffff -> 2
		value <= 0xff_ffff -> 3
		else -> 4
	}

	private fun bytesFor(value: Long, size: Int): ByteArray = ByteArray(size) { index ->
		(value ushr (8 * (size - 1 - index))).toByte()
	}

	private fun writeLong(target: ByteArray, offset: Int, value: Long) {
		for (index in 0 until 8) target[offset + index] = (value ushr (8 * (7 - index))).toByte()
	}

	private const val APPLE_EPOCH_OFFSET = 978307200.0
}
