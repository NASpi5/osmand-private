package net.osmand.plus.mine.search

/**
 * What the places of a kind are to have, as people ask for it: "dog friendly pubs", "cafes with wifi near me", "24 hour pharmacy".
 *
 * [words] is how the title of a search says it, behind the kind and where: typed again, they mean the same. [before] and [after]
 * are what else people say for it, ahead of the kind and behind it. [isOfFood]: nobody asks for it but where one eats and drinks.
 */
enum class Wish(val words: String, before: String = "", after: String = "", internal val isOfFood: Boolean = false) {
	OPEN_NOW("open now", after = "that are open, that is open, thats open, open right now"),
	OPEN_LATE("open late", "late night, late opening", "open at night, open till late, open until late, late night"),
	OPEN_ALWAYS("open 24 hours", "24 hour, 24 hours, 24hr, 24 hr, 24h, 24 7, 24/7, all night",
		"24 hours, 24 7, 24/7, open 24 7, open 24/7, open all night, all night"),
	FREE("for free", "free", "that are free, that is free, free of charge, free entry"),
	OUTDOOR("with outdoor seating", after = "with a garden, with garden, with gardens, with beer garden, with a beer garden, with terrace, " +
		"with a terrace, with outside seating, with seating outside, with tables outside, with outdoor space, outdoor seating", isOfFood = true),
	WIFI("with wifi", after = "with wi-fi, with free wifi, with free wi-fi, with internet"),
	MUSIC("with live music", "live music", "with music, live music", isOfFood = true),
	DOGS("where dogs are allowed", "dog friendly, dog-friendly",
		"dog friendly, dog-friendly, that allow dogs, that welcome dogs, that are dog friendly, with a dog, with my dog"),
	WHEELCHAIR("with wheelchair access", "wheelchair accessible, wheelchair friendly, accessible, step free",
		"wheelchair accessible, with step free access, with disabled access, for wheelchairs"),
	VEGETARIAN("with vegetarian options", "vegetarian friendly, veggie friendly, vegetarian, veggie", "with vegetarian food, vegetarian options, for vegetarians", true),
	VEGAN("with vegan options", "vegan friendly, vegan", "with vegan food, vegan options, for vegans", true),
	GLUTEN_FREE("with gluten free options", "gluten free, gluten-free", "with gluten free food, gluten free options", true),
	HALAL("with halal food", "halal", "halal, that are halal", true),
	TAKEAWAY("with takeaway", after = "that do takeaway, for takeaway, to take away, to go, takeaway, takeout", isOfFood = true),
	DELIVERY("with delivery", after = "that deliver, that delivers, delivery", isOfFood = true),
	COVERED("under a roof", "covered, sheltered", "with a roof, under cover, that are covered, that is covered"),
	BABY_CHANGING("with baby changing", after = "with changing table, with a changing table, with baby change");

	/** It is about when a place is open, not about what it has. */
	val isOfHours: Boolean get() = this == OPEN_NOW || this == OPEN_LATE || this == OPEN_ALWAYS

	internal val before: List<List<String>> = phrases(before)
	internal val after: List<List<String>> = phrases("$words, $after")

	/** Those of [after] that stand in no name: a "Lucky Star Takeaway" is a name. */
	internal val afterAll: List<List<String>> = this.after.filter { it.size > 1 && it[0] in SAYING }
}

/** What a wish begins with where it says so. */
private val SAYING = setOf("with", "that", "thats", "where", "for", "under", "open")

/** The longest first: "open 24 hours" ends with "24 hours" as well. */
private fun phrases(all: String): List<List<String>> =
	all.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(' ') }.sortedByDescending { it.size }
