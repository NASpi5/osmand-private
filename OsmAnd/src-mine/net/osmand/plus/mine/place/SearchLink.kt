package net.osmand.plus.mine.place

import net.osmand.data.LatLon

/**
 * A link that asks for a search, in the form that Google wants websites to use or as OpenStreetMap has it: for [words], near the spot [at] if the link shows a map, or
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
				else -> null
			}
			if (text.isNullOrEmpty()) {
				return null
			}
			val spot = spotOf(text)
			return if (spot != null) SearchLink(null, spot) else SearchLink(text, parts.middle)
		}
	}
}
