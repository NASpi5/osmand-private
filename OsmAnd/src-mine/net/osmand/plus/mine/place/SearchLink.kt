package net.osmand.plus.mine.place

import net.osmand.data.LatLon

/**
 * A link that asks for a search, in the form that Google wants websites to use, or as OpenStreetMap and Apple have it: for [words], near the spot [at] if the link shows a map, or
 * for that spot alone. OsmAnd's parser takes the middle of that map for the place, or finds nothing.
 */
class SearchLink private constructor(val words: String?, val at: LatLon?) {

	companion object {

		/** Null for any other link, one to a place among them. */
		@JvmStatic
		fun of(link: String): SearchLink? {
			val parts = LinkParts(link)
			val text = when {
				parts.isGoogle -> parts.after("/maps/search")?.let { parts.asked("query", "q") ?: it.firstOrNull() }
					// Only a map, or the view from a street, which we have not
					?: parts.asked("center", "viewpoint")?.takeIf { parts.asked("map_action") != null }
				parts.isOpenStreetMap -> parts.after("/search")?.let { parts.asked("query", "q") }
				parts.isApple -> return ofApple(parts)
				else -> null
			}
			return of(text, parts.middle)
		}

		private fun of(text: String?, middle: LatLon?): SearchLink? {
			if (text.isNullOrEmpty()) {
				return null
			}
			val spot = spotOf(text)
			return if (spot != null) SearchLink(null, spot) else SearchLink(text, middle)
		}

		/**
		 * "/search?query=pizza&center=51.5,-0.12", or as it was before "?q=pizza&sll=51.5,-0.12". An address has a name of its own to it for the most part, which nobody else knows.
		 * Where the link gives the spot of a place, the words are what that is called, and OsmAnd's parser has it.
		 */
		private fun ofApple(parts: LinkParts): SearchLink? {
			if (parts.asked("ll", "coordinate") != null) {
				return null
			}
			val middle = parts.asked("center", "sll", "near")?.let(::spotOf)
			return of(parts.asked("query", "address", "q"), middle) ?: middle?.let { SearchLink(null, it) }
		}
	}
}
