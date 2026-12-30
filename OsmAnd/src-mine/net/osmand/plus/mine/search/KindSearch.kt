package net.osmand.plus.mine.search

import net.osmand.data.LatLon

/** The places of a kind, to be shown on the map: where that is, around the phone, or around another place. */
class KindSearch(
	val kind: PlaceKind,
	/** "Pubs near King's Cross open now": typed again, it finds the same. */
	val title: String,
	/** What the place is that they are near to, and where. Without one, which kinds of places have it, if that is no kind itself. */
	val detail: String = "",
	/** Null for the part of the map that is on the screen. */
	val around: LatLon? = null,
	/** The most of the map to show around that. */
	val zoom: Int = CLOSE_ZOOM,
	/** What the places are to have. */
	val wishes: Set<Wish> = emptySet()
) {
	companion object {
		/** Some two kilometres of streets across the screen. */
		const val CLOSE_ZOOM = 15
	}
}
