package net.osmand.plus.mine.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.system.exitProcess

/** The files of letters that the map's engine reads: a letter that is drawn here, read back as the engine does it. */
private class LettersLab {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	/** Goes through the fields of a message: the number of each, its value or its bytes. */
	private fun fields(bytes: ByteArray): List<Pair<Int, Any>> {
		val found = ArrayList<Pair<Int, Any>>()
		var at = 0
		fun short(): Int {
			var value = 0
			var shift = 0
			while (true) {
				val next = bytes[at++].toInt()
				value = value or (next and 0x7F shl shift)
				if (next >= 0) return value
				shift += 7
			}
		}
		while (at < bytes.size) {
			val key = short()
			if (key and 7 == 0) {
				found += key shr 3 to short()
			} else {
				val size = short()
				found += key shr 3 to bytes.copyOfRange(at, at + size)
				at += size
			}
		}
		return found
	}

	private fun signed(value: Int) = (value ushr 1) xor -(value and 1)

	/** A disc: as round as a letter gets, and how far each pixel is from its edge is known. */
	private fun disc(code: Int, radius: Float): DrawnLetter {
		val scale = DrawnLetter.SCALE
		val side = Math.ceil(radius * 2.0).toInt()
		val all = (side + 2 * DrawnLetter.EDGE) * scale
		val stride = all + 7
		val covered = ByteArray(stride * all)
		for (y in 0 until all) {
			for (x in 0 until all) {
				// How much of the pixel is covered, from 8 times 8 points in it
				val inside = (0 until 64).count { hypot(x + (it % 8 + 0.5f) / 8 - all / 2f, y + (it / 8 + 0.5f) / 8 - all / 2f) <= radius * scale }
				covered[y * stride + x] = (inside * 255 / 64).toByte()
			}
		}
		return DrawnLetter(code, side, side, 1, side - DrawnLetter.LINE, side + 2, covered, stride)
	}

	fun run(): Boolean {
		val file = LetterFile("plain", 256)
		file.add(DrawnLetter(256, 0, 0, 0, -26, 6, ByteArray(0), 0))
		file.add(disc(300, 7f))
		file.add(disc(511, 40.5f))
		val stack = fields(fields(file.toBytes()).single().second as ByteArray)
		check("the name of the font and which letters", String(stack[0].second as ByteArray) == "plain" && String(stack[1].second as ByteArray) == "256-511", stack.size)
		val letters = stack.drop(2).map { fields(it.second as ByteArray).toMap() }
		check("each letter by its number", letters.map { it[1] } == listOf(256, 300, 511), letters.map { it[1] })
		val space = letters[0]
		check("a space has a width and no picture", space[2] == null && space[3] == 0 && space[4] == 0 && signed(space[6] as Int) == -26 && space[7] == 6, space)
		for ((letter, radius) in letters.drop(1).zip(listOf(7f, 40.5f))) {
			val side = letter[3] as Int
			val field = letter[2] as ByteArray
			val wide = side + 6
			check("the field of a letter is as large as the engine reckons", field.size == wide * wide && signed(letter[5] as Int) == 1 && signed(letter[6] as Int) == side - 26, listOf(side, field.size))
			var most = 0f
			for (at in field.indices) {
				val away = hypot(at % wide + 0.5f - wide / 2f, at / wide + 0.5f - wide / 2f) - radius
				val wanted = (255 - 255 * (away / 8 + 0.25f)).coerceIn(0f, 255f)
				most = maxOf(most, abs(wanted - (field[at].toInt() and 0xFF)))
			}
			// One pixel is 32. Where the edge runs between two of the drawn pixels it counts as half of one further off, on both sides
			check("and tells how far the edge is, to a quarter of a pixel", most <= 8, most)
		}
		val began = System.nanoTime()
		val many = LetterFile("plain", 0)
		val letter = disc(65, 9f)
		repeat(2000) { many.add(letter) }
		println("a letter takes ${(System.nanoTime() - began) / 2000 / 1000} microseconds")
		println("$right right, $wrong wrong")
		return wrong == 0
	}
}

fun main() {
	if (!LettersLab().run()) {
		exitProcess(1)
	}
}
