package net.osmand.plus.mine.search

import net.osmand.data.Amenity

/**
 * Where in the town one gets each of the things of our list (res/raw/mine_things.txt): how many places have it for what they are, and which of the
 * others for a word in their name, to be looked through for those that have something else. A hairdresser called "Luscious Locks" sells none.
 */
internal class LabThings(private val things: List<PlaceKind>, private val maps: LabMaps) {

	fun tell(say: (String) -> Unit) {
		val began = System.nanoTime()
		val places = maps.ofTown(things)
		say("\nthings: ${things.size}, looked for in ${places.size} places, which were read in ${millisSince(began)} ms")
		val byType = HashMap<String, ArrayList<Amenity>>()
		places.forEach { place -> typesOf(place).forEach { byType.getOrPut(it) { ArrayList() }.add(place) } }
		things.forEach { say(tellOf(it, byType)) }
		say("things: all of them looked for in ${millisSince(began)} ms")
	}

	private fun tellOf(thing: PlaceKind, byType: Map<String, List<Amenity>>): String {
		val began = System.nanoTime()
		val (told, others) = thing.partsAt(PlaceKind.SURE).partition { it.isTold }
		val found = byType.filterKeys(thing::mayBe).values.flatten().distinctBy { it.id to it.subType }.mapNotNull { place -> thing.rankOf(place)?.let { place to it } }
		val named = found.map { it.first }.filter { place -> told.any { it.accepts(place, typesOf(place)) } }
		val ranks = found.groupingBy { it.second }.eachCount()
		val (alone, both) = named.partition { place -> others.none { it.accepts(place, typesOf(place)) } }
		// Those that nothing but the word speaks for come first
		val examples = (alone + both).map { place -> "${place.name.orEmpty()} (${place.subType})" + thing.mentionIn(place)?.let { ": $it" }.orEmpty() }.distinct().take(MOST_TOLD)
		return "thing ${thing.title} | word ${named.size}, ${alone.size} alone | sure ${ranks[PlaceKind.SURE] ?: 0}, likely ${ranks[PlaceKind.LIKELY] ?: 0}, " +
			"may be ${ranks[PlaceKind.MAYBE] ?: 0} | ${millisSince(began)} ms | " + examples.joinToString("; ")
	}

	private fun typesOf(place: Amenity): List<String> = place.subType.orEmpty().split(';')

	private fun millisSince(began: Long): Long = (System.nanoTime() - began) / 1_000_000

	private companion object {
		const val MOST_TOLD = 12
	}
}
