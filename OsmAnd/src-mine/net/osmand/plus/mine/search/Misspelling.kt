package net.osmand.plus.mine.search

import kotlin.math.abs
import kotlin.math.min
import net.osmand.search.core.spatial.SpatialTypoSuggestions

/**
 * How the words of a name that was typed compare with those of one that may be meant: by their letters, and by how they are said.
 * [known]: words that names have. One of these is hardly misspelt: the Australian embassy is not that of Austria.
 */
internal class Misspelling(private val typed: List<String>, private val known: Set<String>) {

	private val sounds = typed.map(SpatialTypoSuggestions::soundOf)

	/** A single word is said like more names than one of several, all of which have to be there. */
	private val leastSound = if (typed.size > 1) LEAST_SOUND - 1 else LEAST_SOUND

	/**
	 * How many slips are between the two: a letter too many or too few, one that is taken for another or stands next to it on the
	 * keyboard, or two that have changed places. A word that is said the same has one. 0 for the same words, null for another name.
	 */
	fun slipsTo(name: List<String>): Int? {
		if (name.size != typed.size) {
			return null
		}
		var all = 0
		for (i in typed.indices) {
			all += slips(i, name[i]) ?: return null
		}
		return all.takeIf { it <= maxOf(MOST_IN_WORD, typed.size) }
	}

	/** Not only said like it: each word is no more than two letters off. */
	fun isCloseTo(name: List<String>): Boolean = name.size == typed.size && typed.indices.all { distance(typed[it], name[it]) <= MOST_IN_WORD }

	private fun slips(at: Int, word: String): Int? {
		val mine = typed[at]
		if (mine == word) {
			return 0
		}
		if (mine.length < LEAST || word.length < LEAST - 1 || abs(mine.length - word.length) > MOST_IN_WORD || !isTakenFor(mine[0], word[0])) {
			return null
		}
		val letters = distance(mine, word)
		val slips = when {
			letters <= (if (mine.length < LONG) 1 else MOST_IN_WORD) -> letters
			// "Pharm" sounds like "forum", and is nothing like it to look at
			letters * 2 <= mine.length + 1 && sounds[at].length >= leastSound && sounds[at] == SpatialTypoSuggestions.soundOf(word) -> 1
			else -> return null
		}
		return if (mine in known) slips + 1 else slips
	}

	private fun distance(a: String, b: String): Int {
		var before = IntArray(b.length + 1)
		var last = IntArray(b.length + 1) { it }
		var row = IntArray(b.length + 1)
		for (i in 1..a.length) {
			row[0] = i
			for (j in 1..b.length) {
				val other = if (a[i - 1] == b[j - 1]) 0 else if (isTakenFor(a[i - 1], b[j - 1]) || isNextTo(a[i - 1], b[j - 1])) 1 else 2
				row[j] = min(min(last[j], row[j - 1]) + 1, last[j - 1] + other)
				if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
					row[j] = min(row[j], before[j - 2] + 1)
				}
			}
			before = last.also { last = row; row = before }
		}
		return last[b.length]
	}

	/** Whether two letters can be the same to the ear. */
	private fun isTakenFor(a: Char, b: Char): Boolean = a == b || ALIKE.any { a in it && b in it }

	/** Whether a finger that wants one can hit the other. */
	private fun isNextTo(a: Char, b: Char): Boolean {
		val (row, column) = KEYS[a] ?: return false
		val (otherRow, otherColumn) = KEYS[b] ?: return false
		return abs(row - otherRow) <= 1 && abs(column - otherColumn) <= 1
	}

	private companion object {
		/** A shorter word is like too many others. */
		const val LEAST = 4
		/** From here on a word may have two slips. */
		const val LONG = 8
		const val MOST_IN_WORD = 2
		const val LEAST_SOUND = 4
		val ALIKE = listOf("aeiouy", "ckqszx", "fpv", "dt", "gj", "mn", "vw", "bp")

		/** In which row of the keyboard a letter stands, and how far along: each row begins a bit further in than the one above it. */
		val KEYS: Map<Char, Pair<Int, Float>> = listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.25f, "zxcvbnm" to 0.75f)
			.flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, letter -> letter to (row to i + start) } }.toMap()
	}
}
