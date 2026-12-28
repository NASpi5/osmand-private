package net.osmand.plus.mine.search

import kotlin.math.abs
import kotlin.math.min
import net.osmand.search.core.spatial.SpatialTypoSuggestions

/** How the words of a name that was typed compare with those of one that may be meant: by their letters, and by how they are said. */
internal class Misspelling(private val typed: List<String>) {

	private val sounds = typed.map(SpatialTypoSuggestions::soundOf)

	/**
	 * How many slips are between the two: a letter too many or too few, another one, or two that have changed places. A word that is said
	 * the same has one. 0 for the same words, null for another name.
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

	private fun slips(at: Int, word: String): Int? {
		val mine = typed[at]
		if (mine == word) {
			return 0
		}
		if (mine.length < LEAST || word.length < LEAST - 1 || abs(mine.length - word.length) > MOST_IN_WORD) {
			return null
		}
		val most = if (mine.length < LONG) 1 else MOST_IN_WORD
		val slips = if (mine[0] == word[0]) distance(mine, word).takeIf { it <= most } else null
		return slips ?: 1.takeIf { sounds[at].length >= LEAST_SOUND && isBegunAlike(mine[0], word[0]) && sounds[at] == SpatialTypoSuggestions.soundOf(word) }
	}

	/** Whether two letters can be the same sound at the beginning of a word. */
	private fun isBegunAlike(a: Char, b: Char): Boolean = a == b || ALIKE.any { a in it && b in it }

	private fun distance(a: String, b: String): Int {
		var before = IntArray(b.length + 1)
		var last = IntArray(b.length + 1) { it }
		var row = IntArray(b.length + 1)
		for (i in 1..a.length) {
			row[0] = i
			for (j in 1..b.length) {
				row[j] = min(min(last[j], row[j - 1]) + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
				if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
					row[j] = min(row[j], before[j - 2] + 1)
				}
			}
			before = last.also { last = row; row = before }
		}
		return last[b.length]
	}

	private companion object {
		/** A shorter word is like too many others. */
		const val LEAST = 4
		/** From here on a word may have two slips. */
		const val LONG = 8
		const val MOST_IN_WORD = 2
		const val LEAST_SOUND = 4
		val ALIKE = listOf("aeiouy", "ckqszx", "fp")
	}
}
