package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.search.core.SearchResult

/**
 * What a [TypedSearch] asks, and whom it tells: the search page with the maps on the phone, or the search lab
 * (mine-test/search), which runs the very same searches on a computer. A search lives on one thread. It is told there, and
 * calls all of this there but for what waits.
 */
internal interface SearchHost {

	val kinds: PlaceKinds
	val questions: Questions
	val words: SearchWords
	val services: OnlineSearch
	val world: WorldPlaces

	/** The rows that stand above the list for the text. */
	val above: List<RowAbove>

	/** True while the next place tapped is not opened but taken: as home, as a point of a route. */
	val isChoosing: Boolean

	/** How it stands with the search of a service online for the name. */
	var online: Online

	/** Something may still come. */
	var isSearching: Boolean

	/** Where to look first: around the phone, or, unless [isNearMe], around the middle of a map that shows another part of the world. */
	fun around(isNearMe: Boolean): LatLon

	/** The language that places are to be named in. */
	fun language(): String

	/** Whether the text in the field is still that of the search. */
	fun isCurrent(search: TypedSearch): Boolean

	/** Runs that on the thread of the search. */
	fun post(block: () -> Unit)

	/** Runs that on another thread, one question to a service after the other. */
	fun ask(question: () -> Unit)

	/** What goes by the name on the maps: see [PlaceFinder]. */
	fun find(name: String, around: LatLon, typing: Boolean, onFound: (Found) -> Unit)

	/** The places of a kind nearest to the spot, or around here, or [isOnWay] along the route of a trip. */
	fun findNearest(kind: PlaceKind, spot: LatLon?, isNearMe: Boolean, onFound: (places: List<Amenity>, isOnWay: Boolean) -> Unit)

	/** Null where nobody knows. */
	fun isOpenNow(place: Amenity): Boolean?

	/** Whether there is a map of that part of the world. Waits. */
	fun covers(at: LatLon): Boolean

	/** What goes by the name in the tiles of the map; null where there is a map to look in. Waits; an IOException if none comes. */
	fun findInTiles(name: String, at: LatLon, isCancelled: () -> Boolean): List<Amenity>?

	fun toResult(place: Amenity): SearchResult

	/** All that was found so far. [corrected]: the spelling it goes by, if that is another one. [isFirst]: of this search. */
	fun show(list: SearchList, corrected: String?, isFirst: Boolean)

	/** What the search key does in the end. [Choice.None]: the list has all there is. */
	fun carryOut(choice: Choice, isOpenNow: Boolean)

	/** How long it took, for the log. */
	fun report(told: String)
}
