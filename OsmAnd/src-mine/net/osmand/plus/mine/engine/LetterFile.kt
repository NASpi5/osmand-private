package net.osmand.plus.mine.engine

import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A letter as it was drawn, [SCALE] times as large as the engine wants it: how much of each pixel it covers, 0 to 255, in rows of [stride]
 * from the upper left corner of the field around it. The rest is in the engine's pixels, of which an em has [EM].
 */
internal class DrawnLetter(val code: Int, val width: Int, val height: Int, val left: Int, val top: Int, val advance: Int,
	val covered: ByteArray, val stride: Int) {

	companion object {
		/** The engine draws a letter from one of this size, whatever size it is on the map. */
		const val EM = 24

		/** So many pixels lie around each letter: its white edge is drawn from what they say. */
		const val EDGE = 3

		/** Of three pixels the middle one has its centre where the engine's pixel has it. */
		const val SCALE = 3

		/** Where the letters stand is told from here, over the line they stand on. The engine takes it for granted. */
		const val LINE = 26
	}
}

/**
 * A file of letters as the engine reads them: each as a field of distances to its edge, from which it is drawn at any size and with a
 * white edge around it. The format is that of Mapbox's vector tiles, "glyphs". Free of Android: the lab checks it.
 */
internal class LetterFile(private val font: String, private val first: Int) {

	private val letters = Message()
	private val distances = EdgeDistances()

	var count = 0
		private set

	fun add(letter: DrawnLetter) {
		val told = Message()
		told.number(1, letter.code)
		if (letter.width > 0 && letter.height > 0) {
			told.bytes(2, fieldOf(letter))
		}
		told.number(3, letter.width)
		told.number(4, letter.height)
		told.signed(5, letter.left)
		told.signed(6, letter.top)
		told.number(7, letter.advance)
		letters.bytes(3, told.toBytes())
		count++
	}

	fun toBytes(): ByteArray {
		val stack = Message()
		stack.bytes(1, font.toByteArray())
		stack.bytes(2, "$first-${first + LETTERS - 1}".toByteArray())
		stack.append(letters)
		val all = Message()
		all.bytes(1, stack.toBytes())
		return all.toBytes()
	}

	/** 191 at the edge, more inside, less outside, down to nothing at six pixels from it. */
	private fun fieldOf(letter: DrawnLetter): ByteArray {
		val scale = DrawnLetter.SCALE
		val width = letter.width + 2 * DrawnLetter.EDGE
		val height = letter.height + 2 * DrawnLetter.EDGE
		val far = distances.of(letter.covered, width * scale, height * scale, letter.stride)
		return ByteArray(width * height) { at ->
			val x = at % width * scale + scale / 2
			val y = at / width * scale + scale / 2
			val away = far[y * width * scale + x] / scale
			(255 - 255 * (away / REACH + CUT)).roundToInt().coerceIn(0, 255).toByte()
		}
	}

	/** A message of the format: numbers and bytes, each with the number of its field. */
	private class Message {
		private val out = ByteArrayOutputStream()

		fun number(field: Int, value: Int) {
			short(field shl 3)
			short(value)
		}

		fun signed(field: Int, value: Int) = number(field, (value shl 1) xor (value shr 31))

		fun bytes(field: Int, value: ByteArray) {
			short((field shl 3) or 2)
			short(value.size)
			out.write(value, 0, value.size)
		}

		fun append(other: Message) = other.out.writeTo(out)

		fun toBytes(): ByteArray = out.toByteArray()

		private fun short(value: Int) {
			var rest = value
			while (rest and 0x7F.inv() != 0) {
				out.write(rest and 0x7F or 0x80)
				rest = rest ushr 7
			}
			out.write(rest)
		}
	}

	companion object {
		/** So many letters are in a file. */
		const val LETTERS = 256

		// What the engine reckons with: the distance that a field tells of, and how much of it lies inside the letter
		private const val REACH = 8f
		private const val CUT = 0.25f
	}
}

/**
 * How far each pixel is from the edge of what is drawn, exactly, by Felzenszwalb and Huttenlocher; what a pixel at the edge is covered tells
 * where in it the edge runs, as in Mapbox's TinySDF. Its arrays are kept from one letter to the next: for one thread.
 */
internal class EdgeDistances {
	private var outside = FloatArray(0)
	private var inside = FloatArray(0)

	// For one row or column: its values, the parabolas that make its lower edge, and where one gives way to the next
	private var values = FloatArray(0)
	private var parabolas = IntArray(0)
	private var bounds = FloatArray(0)

	/** In pixels from the middle of each to the edge, row by row without a gap; less than nothing inside. */
	fun of(covered: ByteArray, width: Int, height: Int, stride: Int): FloatArray {
		val size = width * height
		if (outside.size < size) {
			outside = FloatArray(size)
			inside = FloatArray(size)
		}
		val length = max(width, height)
		if (values.size < length) {
			values = FloatArray(length)
			parabolas = IntArray(length)
			bounds = FloatArray(length + 1)
		}
		for (y in 0 until height) {
			for (x in 0 until width) {
				val share = (covered[y * stride + x].toInt() and 0xFF) / 255f
				val away = 0.5f - share
				val at = y * width + x
				outside[at] = if (share >= 1f) 0f else if (share <= 0f) FAR else if (away > 0f) away * away else 0f
				inside[at] = if (share <= 0f) 0f else if (share >= 1f) FAR else if (away < 0f) away * away else 0f
			}
		}
		transform(outside, width, height)
		transform(inside, width, height)
		for (at in 0 until size) {
			outside[at] = sqrt(outside[at]) - sqrt(inside[at])
		}
		return outside
	}

	private fun transform(grid: FloatArray, width: Int, height: Int) {
		for (x in 0 until width) {
			line(grid, x, width, height)
		}
		for (y in 0 until height) {
			line(grid, y * width, 1, width)
		}
	}

	private fun line(grid: FloatArray, start: Int, step: Int, length: Int) {
		parabolas[0] = 0
		bounds[0] = -FAR
		bounds[1] = FAR
		values[0] = grid[start]
		var last = 0
		for (at in 1 until length) {
			values[at] = grid[start + at * step]
			var meet: Float
			do {
				val before = parabolas[last]
				meet = (values[at] - values[before] + at * at - before * before) / (at - before) / 2f
			} while (meet <= bounds[last] && --last > -1)
			last++
			parabolas[last] = at
			bounds[last] = meet
			bounds[last + 1] = FAR
		}
		last = 0
		for (at in 0 until length) {
			while (bounds[last + 1] < at) {
				last++
			}
			val from = parabolas[last]
			val away = at - from
			grid[start + at * step] = values[from] + away * away
		}
	}

	private companion object {
		const val FAR = 1e20f
	}
}
