package net.osmand.plus.mine.directions

import net.osmand.router.GeneralRouter
import net.osmand.router.RouteSegmentResult
import net.osmand.shared.routing.GeneralRouterProfile
import kotlin.math.max

/**
 * How long a way takes on foot or by bicycle, told as other maps do: by one pace for all of it, and more for each metre that it goes up.
 *
 * OsmAnd's profiles have a speed for each kind of road and a halt at each crossing with lights. That is made to choose a good way, and does. But where there is a crossing at every corner the
 * times are half as long again as they should be: 57 minutes for a walk of 3 km in the middle of London.
 */
class Pace private constructor(private val metresPerSecond: Double, private val climb: Double, private val isRidden: Boolean) {

	/** Gives each piece of a way its time and speed. */
	fun tell(way: List<RouteSegmentResult>) {
		for (piece in way) {
			val road = piece.getObject()
			val metres = piece.distance.toDouble()
			// A ferry has its own
			if (metres <= 0 || road.route == "ferry") {
				continue
			}
			val speed = when {
				!isRidden -> metresPerSecond
				road.highway == "steps" -> CARRIED
				road.getValue("bicycle") == "dismount" -> WALKED
				else -> metresPerSecond
			}
			val seconds = (metres + climb * upOf(piece)) / speed
			piece.segmentTime = seconds.toFloat()
			piece.setSegmentSpeed((metres / seconds).toFloat())
		}
	}

	/** So many metres it goes up in all. */
	private fun upOf(piece: RouteSegmentResult): Double {
		// How far on and how high, for each point of the road; nothing where the map has no heights
		val heights = piece.getObject().calculateHeightArray() ?: return 0.0
		val step = if (piece.isForwardDirection) 1 else -1
		var up = 0.0
		var i = piece.startPointIndex
		while (i != piece.endPointIndex) {
			val next = i + step
			if (2 * max(i, next) + 1 < heights.size) {
				up += max(0f, heights[2 * next + 1] - heights[2 * i + 1])
			}
			i = next
		}
		return up
	}

	companion object {
		/** Three miles an hour, by which Google Maps goes too. */
		private const val WALKED = 1.34
		/** Ten miles an hour, stops and all: TfL's planner tells 15 to 18 km/h for rides in London. */
		private const val RIDDEN = 4.47
		/** With a bicycle up or down some steps. */
		private const val CARRIED = 0.4
		/** A metre up takes as long as so many along (Scarf's rule, as in OsmAnd). */
		private const val WALKED_UP = 7.92
		private const val RIDDEN_UP = 8.2

		/** On the flat, in metres a second. */
		fun onFlat(isRidden: Boolean): Double = if (isRidden) RIDDEN else WALKED

		/** Null for all who are neither on foot nor on a bicycle. [own]: the speed that the user has set in OsmAnd's settings, if any. */
		@JvmStatic
		fun of(router: GeneralRouter, own: Float?): Pace? = when (router.profile) {
			GeneralRouterProfile.PEDESTRIAN -> Pace(own?.toDouble() ?: WALKED, WALKED_UP, false)
			GeneralRouterProfile.BICYCLE -> Pace(own?.toDouble() ?: RIDDEN, RIDDEN_UP, true)
			else -> null
		}
	}
}
