@file:JvmName("PlaceRows")

package net.osmand.plus.mine.place

/** Mapping data rather than facts about the place: when it was last checked, the floor it is on, its source. */
private val HIDDEN = setOf("check_date", "level", "survey:date", "source", "fixme")
private val HIDDEN_PREFIXES = listOf("check_date:", "source:")

/** Whether the place sheet leaves out the row of [key], as Google Maps has no such rows. */
fun hides(key: String?): Boolean =
	key != null && (key in HIDDEN || HIDDEN_PREFIXES.any { key.startsWith(it) })
