package net.osmand.plus.mine.search

import java.text.Normalizer
import java.util.Locale
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/**
 * Orders results the way Google's suggestions do: first the names that start with what was typed,
 * then the names in which every typed word starts a word, then the rest. OsmAnd ranks by kind of
 * place and distance only, and also finds places through their brand, street or other tags, so "kin"
 * put a Greene King pub above King's Cross. Its order still holds within each group.
 */
internal class NameRanking(query: String) {

	private val typed = words(query)
	private val phrase = typed.joinToString(" ")

	fun rank(results: List<SearchResult>): List<SearchResult> =
		if (typed.isEmpty()) results
		else results.map { it to group(it) }.sortedBy { it.second }.map { it.first }

	/** True for a result whose name holds every typed word, at the start of a word of its own. */
	fun fits(result: SearchResult): Boolean = typed.isNotEmpty() && group(result) != REST

	/**
	 * The place whose full name was typed ("10 Downing Street"), or null if there is none, or if there are
	 * several in different spots ("Starbucks").
	 */
	fun onlyMatch(results: List<SearchResult>): SearchResult? {
		val matches = results.filter { result ->
			result.objectType != ObjectType.SUGGESTION && result.location != null
				&& names(result).any { words(it) == typed }
		}
		return matches.firstOrNull()?.takeIf { first ->
			matches.all { MapUtils.getDistance(it.location, first.location) <= SAME_SPOT_M }
		}
	}

	private fun group(result: SearchResult): Int =
		if (result.objectType == ObjectType.SUGGESTION) STARTS
		else names(result).minOfOrNull { group(words(it)) } ?: REST

	private fun names(result: SearchResult): List<String> = buildList {
		// A house is its number on a street: "10 Downing Street"
		add(if (result.objectType == ObjectType.HOUSE) "${result.localeName} ${result.localeRelatedObjectName.orEmpty()}"
		else result.localeName.orEmpty())
		result.alternateName?.let { add(it) }
		result.otherNames?.let { addAll(it) }
	}

	private fun group(name: List<String>): Int = when {
		name.isEmpty() -> REST
		name.joinToString(" ").startsWith(phrase) -> STARTS
		typed.all { word -> name.any { it.startsWith(word) } } -> WORDS
		else -> REST
	}

	private companion object {
		const val STARTS = 0
		const val WORDS = 1
		const val REST = 2
		const val SAME_SPOT_M = 200

		val MARKS = Regex("\\p{M}+")
		val APOSTROPHES = Regex("['’ʼ]")
		val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

		/** "King's Cross St. Pancras" and "kings cross st pancras" give the same words. */
		fun words(text: String): List<String> =
			Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
				.replace(APOSTROPHES, "").split(SEPARATORS).filter { it.isNotEmpty() }
	}
}
