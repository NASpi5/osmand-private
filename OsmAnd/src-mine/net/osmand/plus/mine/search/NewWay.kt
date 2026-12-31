package net.osmand.plus.mine.search

import net.osmand.data.LatLon
import net.osmand.plus.mine.directions.AskedStop
import net.osmand.plus.routepreparationmenu.data.PointType

/** One end of a way that is asked for: where the phone is, if it is not [at] a place. A spot on the map has no [name]. */
class WayEnd(val at: LatLon?, val name: String? = null) {

	val isHere: Boolean get() = at == null

	companion object {
		val HERE = WayEnd(null)
	}
}

/**
 * Directions that are asked for, as far as their ends are known: they open once both are. Those of a link may go by some [stops], and where it has only words for both ends, these are
 * the [words] for where the way leads: they have their turn after the start.
 */
class NewWay(val start: WayEnd? = WayEnd.HERE, val end: WayEnd? = null, val stops: List<AskedStop> = emptyList(), val words: String? = null) {

	/** The end that is still to be chosen. */
	val missing: PointType get() = if (end == null) PointType.TARGET else PointType.START

	/** It leads from where the phone is to a place that is still to be chosen. */
	val isFromHere: Boolean get() = start?.isHere == true && end == null

	/** Whether the phone is at one of the ends. */
	val hasHere: Boolean get() = start?.isHere == true || end?.isHere == true

	/** The same way in the other direction. */
	val back: NewWay get() = NewWay(end, start, stops.asReversed())

	fun endAt(point: PointType): WayEnd? = if (point == PointType.START) start else end

	/** With the [place] at that end. The phone cannot be at both of them. */
	fun with(point: PointType, place: WayEnd): NewWay {
		val other = (if (point == PointType.START) end else start)?.takeIf { !it.isHere || !place.isHere }
		return if (point == PointType.START) NewWay(place, other, stops, words) else NewWay(other, place, stops)
	}
}
