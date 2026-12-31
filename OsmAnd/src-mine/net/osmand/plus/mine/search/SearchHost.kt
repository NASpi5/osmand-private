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
	val ways: Ways
	val words: SearchWords
	val services: OnlineSearch
	val world: WorldPlaces
	val photon: Photon

	/** Whether anybody online may be told of the text in the field: see [isToBeTold]. */
	val mayTell: Boolean get() = true

	/** False for only what the services said before. */
	val asksWorld: Boolean get() = true

	/** Whether all of the world may be looked through for an address or a small place: see [Photon]. */
	val asksFar: Boolean get() = services.asks(SearchService.FAR)

	/** The rows that stand above the list for the text. */
	val above: List<RowAbove>

	/** True while the next place tapped is not opened but taken: as home, as a point of a route. */
	val isChoosing: Boolean

	/** How it stands with the search of a service online for the name. */
	var online: Online

	/** Something may still come. */
	var isSearching: Boolean

	/** Whether the phone is online for sure: a server that cannot be reached then does not take the call. */
	val isOnline: Boolean get() = false

	/** Somebody who may know more of the text could not be reached, or does not answer now. Null once another one did. */
	fun onTrouble(trouble: Online?) = Unit

	/** The maps on the phone have nothing for the text, and somebody online is asked. What is still there of another text is of no use. */
	fun onNothingHere() = Unit

	/** Where to look first: around the phone, or, unless [isNearMe], around the middle of a map that shows another part of the world. */
	fun around(isNearMe: Boolean): LatLon

	/** The middle of the map: a service online is told of that where it is to look first, and never of where the phone is. */
	val middle: LatLon

	/** The language that places are to be named in. */
	fun language(): String

	/** Whether the text in the field is still that of the search. */
	fun isCurrent(search: TypedSearch): Boolean

	/** Runs that on the thread of the search. */
	fun post(block: () -> Unit)

	/** Runs that on another thread after so many milliseconds, one question to a service after the other. */
	fun ask(pause: Long, question: () -> Unit)

	/** The maps have more to say to that search, and it is not the [current one][isCurrent] any more: another letter has been typed. */
	fun isLate(search: TypedSearch)

	/** What many people look for by that name, or by one that it is the beginning of. It is in memory: see [KnownPlaces]. */
	fun known(name: String, around: LatLon): List<KnownPlace>

	/** The best known of a kind of places, around there and no farther away than so many metres, or around here for null. In memory as well. */
	fun knownOf(kind: PlaceKind, around: LatLon, within: Double?): List<KnownPlace>

	/** The chain with many shops around there that the name is that of, or the beginning. In memory as well. */
	fun chain(name: String): String?

	/** What goes by the name on the maps: see [PlaceFinder]. [corrects]: by one that is written much like it as well. */
	fun find(name: String, around: LatLon, typing: Boolean, corrects: Boolean = true, onFound: (Found) -> Unit)

	/** The places of a kind with all the [wishes] that are nearest to the spot, or around here, or [isOnWay] along the route of a trip. */
	fun findNearest(kind: PlaceKind, wishes: Set<Wish>, spot: LatLon?, isNearMe: Boolean, onFound: (places: List<Amenity>, isOnWay: Boolean) -> Unit)

	/** What goes by the name in the tiles of the map; null where there is a map to look in. Waits; an IOException if none comes. */
	fun findInTiles(name: String, at: LatLon, isCancelled: () -> Boolean): List<Amenity>?

	fun toResult(place: Amenity): SearchResult

	/** Home or work, if that is the name, and it has a place. */
	fun ownPlace(name: String): SearchResult?

	/** All that was found so far. [corrected]: the spelling it goes by, if that is another one. [isFirst]: of this search. */
	fun show(list: SearchList, corrected: String?, isFirst: Boolean)

	/** What the search key does in the end. [Choice.None]: the list has all there is. */
	fun carryOut(choice: Choice, wishes: Set<Wish>)

	/** Searches the same text anew, now that there is more to know of the way that it may be: see [Ways]. It [began] before that. */
	fun again(text: String, submitted: Boolean, began: Long)

	/** How long it took, for the log, and the [parts] of that. */
	fun report(told: String, parts: String)
}
