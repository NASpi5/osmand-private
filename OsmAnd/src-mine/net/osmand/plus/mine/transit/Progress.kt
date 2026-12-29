package net.osmand.plus.mine.transit

import net.osmand.data.LatLon

/** What there is to do next on a journey that is under way. */
enum class Doing {
	/** There is time yet until one has to go. */
	LEAVE,
	WALK,
	/** At the stop, until the bus or the train leaves. */
	WAIT,
	RIDE,
	/** The next stop is the one, and it is near. */
	GET_OFF,
	THERE
}

/** Where the phone is, as far as that is known. [accuracy] in metres, [at] by the clock of the day. */
class Fix(val place: LatLon, val accuracy: Float, val at: Long)

/** How far somebody has got on a journey. */
class Progress(
	val doing: Doing,
	/** Which part of the journey that is. */
	val index: Int,
	/** How much of that part lies behind, from 0 to 1. */
	val share: Float,
	/** How far it is still to walk, in metres; 0 where nobody knows. */
	val metres: Int = 0,
	/** Which of the stops of the ride comes next. */
	val next: Int = 0,
	/** Nobody knows where the phone is: the clock says how far one should be. */
	val isByClock: Boolean = false,
	/** The phone is not where the journey goes. */
	val isAstray: Boolean = false,
	/** What one waited for has left, and one still stands there. */
	val isLeft: Boolean = false
) {
	/** The same thing to do as there. */
	fun isAs(other: Progress?): Boolean = other != null && doing == other.doing && index == other.index
}
