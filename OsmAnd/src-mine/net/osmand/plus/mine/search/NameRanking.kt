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

	private val typed = coreOf(query)
	private val phrase = typed.joinToString(" ")
	private val joined = typed.joinToString("")

	/** The results with those first that have the name, how many these are, and how many of them begin with it. */
	class Ranked(val results: List<SearchResult>, val fitting: Int, val beginning: Int)

	fun rank(results: List<SearchResult>): Ranked {
		if (typed.isEmpty()) {
			return Ranked(results, 0, 0)
		}
		val groups = results.map { it to group(it) }.sortedBy { it.second }
		return Ranked(groups.map { it.first }, groups.count { it.second != REST },
			groups.count { it.second == STARTS && it.first.objectType != ObjectType.SUGGESTION })
	}

	/** True for a result whose name holds every typed word, at the start of a word of its own. */
	fun fits(result: SearchResult): Boolean = typed.isNotEmpty() && group(result) != REST

	/** The same for a name alone. */
	fun fits(name: String): Boolean = typed.isNotEmpty() && group(coreOf(name)) != REST

	/** True for a result whose name begins with what was typed. */
	fun begins(result: SearchResult): Boolean =
		typed.isNotEmpty() && result.objectType != ObjectType.SUGGESTION && group(result) == STARTS

	/**
	 * True for a result that is what was typed: its name holds every word, or the engine took each word for
	 * something, as a type and a part of town in "cafes in camden". A map to download is no place yet.
	 */
	fun answers(result: SearchResult): Boolean = when (result.objectType) {
		ObjectType.SUGGESTION, ObjectType.INDEX_ITEM -> false
		else -> fits(result) || result.spatialResult?.let { it.matchedTokens() >= typed.count { word -> word !in JOINING } }
			?: (result.objectType == ObjectType.POI_TYPE)
	}

	/** True for a result called just what was typed. */
	fun isNamed(result: SearchResult): Boolean = typed.isNotEmpty() && names(result).any { name ->
		// "High Street (Camden Town)" is a High Street
		isWhole(coreOf(name)) || name.endsWith(')') && isWhole(coreOf(name.substringBeforeLast('(')))
	}

	private fun isWhole(name: List<String>): Boolean =
		name.size == typed.size && typed.indices.all { typed[it] == name[it] || isShort(typed[it], name[it]) }

	/**
	 * The place whose full name was typed ("10 Downing Street"), or null if there is none, or if there are
	 * several in different spots ("Starbucks").
	 */
	fun onlyMatch(results: List<SearchResult>): SearchResult? {
		val matches = results.filter { result ->
			result.objectType != ObjectType.SUGGESTION && result.location != null && isNamed(result)
		}
		return matches.firstOrNull()?.takeIf { first ->
			matches.all { MapUtils.getDistance(it.location, first.location) <= SAME_SPOT_M }
		}
	}

	private fun group(result: SearchResult): Int =
		if (result.objectType == ObjectType.SUGGESTION) STARTS
		else names(result).minOfOrNull { group(coreOf(it)) } ?: REST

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
		name.size >= typed.size && typed.indices.all { name[it].startsWith(typed[it]) || isShort(typed[it], name[it]) } -> STARTS
		// Written as one word: "PizzaExpress" for "pizza express", "Covent Garden" for "coventgarden"
		typed.size > 1 && name.first().startsWith(joined) || typed.size == 1 && name.size > 1 && name[0] + name[1] == joined -> STARTS
		typed.all { word -> name.any { it.startsWith(word) || isShort(word, it) } } -> WORDS
		else -> REST
	}

	/** "Kings Rd" is the King's Road. */
	private fun isShort(typed: String, word: String): Boolean = SHORT[typed]?.contains(word) == true

	/** The words that tell a name from others: "Marks and Spencer" is written "Marks & Spencer", and nobody types "The". */
	private fun coreOf(text: String): List<String> {
		val words = wordsOf(text)
		val core = words.filterIndexed { i, word -> word != "and" && !(i == 0 && word == "the") }
		return core.ifEmpty { words }
	}

	private companion object {
		const val STARTS = 0
		const val WORDS = 1
		const val REST = 2
		const val SAME_SPOT_M = 200

		val SHORT = mapOf("st" to setOf("street", "saint"), "rd" to setOf("road"), "sq" to setOf("square"), "ave" to setOf("avenue"),
			"av" to setOf("avenue"), "ln" to setOf("lane"), "gdns" to setOf("gardens"), "gdn" to setOf("garden"), "pl" to setOf("place"),
			"dr" to setOf("drive", "doctor"), "ct" to setOf("court"), "cres" to setOf("crescent"), "stn" to setOf("station"),
			"blvd" to setOf("boulevard"), "pk" to setOf("park"), "mt" to setOf("mount"), "hosp" to setOf("hospital"),
			"uni" to setOf("university"), "saint" to setOf("st"), "street" to setOf("st"), "road" to setOf("rd"))

		val JOINING = setOf("a", "an", "and", "around", "at", "by", "in", "me", "near", "nearby", "of", "on", "the", "to")
	}
}

/** "King's Cross St. Pancras" and "kings cross st pancras" give the same words. */
internal fun wordsOf(text: String): List<String> =
	Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
		.replace(APOSTROPHES, "").split(SEPARATORS).filter { it.isNotEmpty() }

private val MARKS = Regex("\\p{M}+")
private val APOSTROPHES = Regex("['’ʼ]")
private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
