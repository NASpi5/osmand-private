package net.osmand.plus.mine.search

/** What people shorten, and how the names on the maps have it. Not "st" and "dr", which are two words each. */
internal val LONG_WORDS = mapOf("ave" to "avenue", "cl" to "close", "cres" to "crescent", "ct" to "court", "gdn" to "garden",
	"gdns" to "gardens", "grn" to "green", "grv" to "grove", "hosp" to "hospital", "jct" to "junction", "jn" to "junction",
	"mt" to "mount", "mus" to "museum", "pk" to "park", "pl" to "place", "rd" to "road", "sq" to "square", "sta" to "station",
	"stn" to "station", "ter" to "terrace", "terr" to "terrace", "uni" to "university", "univ" to "university")

/**
 * A name as the maps on the phone have it, for their search: [inLongWords], and without a "The" or an "and". "The National
 * Gallery" has none there, and "Fortnum and Mason" is "Fortnum & Mason"; OsmAnd's search wants each word, and would take one
 * that the name does not have for another place. Names that have them are found without them as well.
 */
internal fun spelledOut(text: String): String {
	val words = inLongWords(text).split(' ').filter { it.isNotEmpty() }
	val told = words.filterIndexed { i, word -> if (i == 0) !word.equals("the", ignoreCase = true) else word.lowercase() !in JOINING }
	// A space after the last word tells that it is complete, and so it is if an "and" has followed it
	return if (told.isEmpty()) text
		else told.joinToString(" ") + if (text.endsWith(' ') || words.last().lowercase() in JOINING) " " else ""
}

private val JOINING = setOf("and", "&")

/**
 * "Leicester Sq Stn" is "Leicester square station", and "Kings X" is "Kings cross". The last word may be on its way to a
 * longer one, unless a space follows it.
 */
internal fun inLongWords(text: String): String {
	val words = text.trim().split(' ').filter { it.isNotEmpty() }
	if (words.size < 2) {
		return text
	}
	val isComplete = text.endsWith(' ')
	return words.mapIndexed { i, word ->
		val short = word.lowercase().removeSuffix(".")
		when {
			// Nothing else in a name begins with it
			short == "x" && i > 0 -> "cross"
			isComplete || i < words.lastIndex -> LONG_WORDS[short] ?: word
			else -> word
		}
	}.joinToString(" ") + if (isComplete) " " else ""
}
