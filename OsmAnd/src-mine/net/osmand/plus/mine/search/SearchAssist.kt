package net.osmand.plus.mine.search

import net.osmand.search.SearchUICore.SearchResultCollection
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult

/** Decides for the search page when a misspelled query is corrected and when its results go on the map. */
class SearchAssist {

	private var submitted = false
	private val corrections = mutableSetOf<String>()

	/** The query searched in place of the user's text since the last correction, or null. */
	var corrected: String? = null
		private set

	/** The user changed the text, so nothing decided for the previous text holds. */
	fun onQueryEdited() {
		submitted = false
		corrections.clear()
		corrected = null
	}

	/** The user pressed the search key on the keyboard. */
	fun onSubmitted() {
		submitted = true
	}

	fun correction(collection: SearchResultCollection?): String? =
		collection?.let { correction(it.currentSearchResults) }

	/**
	 * The corrected query to search instead, or null. While the user is typing only a query that
	 * finds nothing is corrected; once submitted, every misspelled word is.
	 */
	fun correction(results: List<SearchResult>): String? {
		val text = results.firstOrNull { it.objectType == ObjectType.SUGGESTION }?.localeName?.trim()
		if (text.isNullOrEmpty() || corrections.size >= MAX_CORRECTIONS) {
			return null
		}
		val found = results.any { it.objectType != ObjectType.SUGGESTION }
		return if ((submitted || !found) && corrections.add(text)) "$text ".also { corrected = it } else null
	}

	/** True once after a submit. */
	fun takeSubmitted(): Boolean = submitted.also { submitted = false }

	private companion object {
		const val MAX_CORRECTIONS = 3
	}
}
