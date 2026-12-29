package net.osmand.plus.mine.transit

import net.osmand.data.LatLon
import java.io.IOException

/**
 * Another way for somebody whose journey does not go on as it was planned: from where the phone is, and for who sits in a bus or a train from where one gets
 * off. [withTrains]: gives a journey as its trains are known by now.
 */
internal class OtherWay(private val source: JourneySource, private val to: LatLon, private val wish: TransitWish, private val withTrains: (Journey) -> Journey) {

	/** [index], [isAboard]: at which of its parts somebody is already. */
	class Way(val journey: Journey, val index: Int, val isAboard: Boolean)

	/** Asks for it over the network. [here]: where the phone is, if anybody knows. Null if there is no such way. */
	@Throws(IOException::class)
	fun find(followed: FollowedJourney, here: LatLon?, now: Long): Way? {
		val legs = followed.journey.legs
		val progress = followed.progress
		val index = progress.index
		val leg = legs[index]
		val own = if (!followed.isBegun(index) || progress.isAstray) null else if (leg.leavesOut) leg.untilServed(now) else leg
		val from = own?.to?.place ?: here ?: leg.from.place ?: return null
		val time = if (own == null) TripTime.NOW else TripTime(own.to.at, false)
		val found = source.journeys(from, to, time, wish).map(withTrains).filter { !it.isBroken }.minByOrNull { it.end.at.time + it.rides * CHANGE_MS } ?: return null
		if (own == null) {
			return Way(found, 0, false)
		}
		val rest = found.plan ?: found
		return Way(Journey(legs.take(index) + own + rest.legs, isUnsure = rest.isUnsure, isChangeUnsure = rest.isChangeUnsure), index, true)
	}

	private companion object {
		/** Nobody changes once more to be there two minutes sooner. */
		const val CHANGE_MS = 120_000L
	}
}
