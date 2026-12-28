package net.osmand.plus.mine.search

import net.osmand.search.core.SearchResult

/**
 * What is known by now of the ways that are typed: "King's Cross to Heathrow". Each letter more of where one ends makes a new
 * search, and where it begins stays the same, and so does that nothing goes by the whole text: each is looked for once.
 */
internal class Ways(private val questions: Questions) {

	/** [isAskedOnline]: services online were asked for it as well. */
	private class Start(val place: SearchResult?, val isAskedOnline: Boolean)

	private val starts = HashMap<String, Start>()

	/** A text with a "to" in it that no place on the phone has for its name, nor for the beginning of it. */
	private var noName: String? = null

	/** What the text asks for: where the way ends, once it is known to be one. "King's Cross to" is King's Cross until then. */
	fun read(text: String): Question = questions.read(text).let { question ->
		when {
			!isMaybe(question) || !isNoName(question) -> question
			question.to.isEmpty() -> questions.read(question.from)
			startOf(question) != null -> questions.endOf(question)
			else -> question
		}
	}

	/** It may be a name as well as a way: "Farm to Fork". */
	fun isMaybe(question: Question): Boolean = question.from.isNotEmpty() && !question.isRoute

	/** Nobody has to look: it was looked for, or it has the number of a house in it, or too many words. */
	fun isNoName(way: Question): Boolean = noName?.let { way.name.startsWith(it, ignoreCase = true) } == true
		|| way.name.any { it.isDigit() } || way.name.count { it == ' ' } >= MOST_WORDS

	fun startOf(way: Question): SearchResult? = starts[way.from.lowercase()]?.place

	/** Whether it was looked for where the way begins, online as well if that is [isToAsk]. There may be nothing. */
	fun isStartKnown(way: Question, isToAsk: Boolean): Boolean =
		starts[way.from.lowercase()]?.let { it.place != null || it.isAskedOnline || !isToAsk } == true

	fun keepStart(way: Question, place: SearchResult?, isAskedOnline: Boolean) {
		starts[way.from.lowercase()] = Start(place, isAskedOnline)
	}

	fun keepNoName(way: Question) {
		noName = way.name
	}

	fun clear() {
		starts.clear()
		noName = null
	}

	private companion object {
		const val MOST_WORDS = 6
	}
}
