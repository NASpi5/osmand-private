package net.osmand.plus.mine.directions

import androidx.annotation.StringRes
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteDirectionInfo
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.TurnType
import kotlin.math.roundToInt

/**
 * A step of a route: what to do, where, and how far it goes on from there. [turn] is null at the end of the way. [sign]: what a road sign would say of it, the
 * road or the place that it leads to. [index]: which of the route's turns it is, and [left] how many metres it is from there to the end.
 */
class RouteStep(val text: String, val sign: String, val distance: String, val turn: TurnType?, val place: LatLon, val index: Int, val left: Int)

/** What there is to do at the next turn, and into which road and towards what. [turn] is null at the end of the way. */
class StepAhead(val what: String, val where: String?, val turn: TurnType?)

/**
 * The steps of a route in words, as Google Maps has them: "Head north-east on Strand", "Turn left onto Bow
 * Street". OsmAnd's own words are made to be spoken a moment before each turn.
 */
class RouteSteps(private val app: OsmandApplication) {

	/** [destination]: its name, or empty. A long route has hundreds of steps: not on the UI thread. */
	fun of(route: RouteCalculationResult, destination: String): List<RouteStep> {
		val places = route.immutableAllLocations
		val turns = route.immutableAllDirections
		val steps = ArrayList<Draft>()
		for ((index, direction) in turns.withIndex()) {
			val from = places.getOrNull(direction.routePointOffset) ?: continue
			val place = LatLon(from.latitude, from.longitude)
			val told = Told(route, direction)
			val left = route.getDistanceFromPoint(direction.routePointOffset)
			if (isEnd(direction, route)) {
				steps.add(Draft(arrive(destination), nameOf(destination), null, place, 0, index, left))
			} else if (steps.isEmpty()) {
				val text = head(route, direction, told.road)
				steps.add(Draft(text, told.road ?: text, TurnType.straight(), place, direction.distance, index, left))
			} else if (told.turn.isSkipToSpeak) {
				// A bend that needs no word is part of the step before it, as in OsmAnd's own list
				steps.last().metres += direction.distance
			} else {
				steps.add(Draft(told.words, told.sign, told.turn, place, direction.distance, index, left))
			}
		}
		return steps.map {
			RouteStep(it.text, it.sign, if (it.metres > 0) OsmAndFormatter.getFormattedDistance(it.metres.toFloat(), app) else "",
				it.turn, it.place, it.index, it.left)
		}
	}

	/** One of the turns of the [route] in a few words. [destination]: its name, or empty. */
	fun ahead(direction: RouteDirectionInfo, route: RouteCalculationResult, destination: String): StepAhead {
		if (isEnd(direction, route)) {
			return StepAhead(app.getString(R.string.mine_step_destination), destination.ifEmpty { null }, null)
		}
		val told = Told(route, direction)
		return StepAhead(told.what, told.where, told.turn)
	}

	/** What a road sign would say there: "Exit 32 · M18, The NORTH". [destination]: its name, or empty. */
	fun sign(direction: RouteDirectionInfo, route: RouteCalculationResult, destination: String): String =
		if (isEnd(direction, route)) nameOf(destination) else Told(route, direction).sign

	private fun isEnd(direction: RouteDirectionInfo, route: RouteCalculationResult): Boolean =
		direction.distance == 0 && direction === route.immutableAllDirections.lastOrNull()

	private fun nameOf(destination: String): String = destination.ifEmpty { app.getString(R.string.mine_step_destination) }

	private class Draft(val text: String, val sign: String, val turn: TurnType?, val place: LatLon, var metres: Int, val index: Int, val left: Int)

	private fun arrive(destination: String): String =
		if (destination.isEmpty()) app.getString(R.string.mine_step_arrive)
		else app.getString(R.string.mine_step_arrive_at, destination)

	/** The first step: which way to set off. */
	private fun head(route: RouteCalculationResult, direction: RouteDirectionInfo, road: String?): String {
		val places = route.immutableAllLocations
		val from = places[direction.routePointOffset]
		// The first places of a route may lie within a stride of each other
		val to = places.asSequence().drop(direction.routePointOffset + 1)
			.firstOrNull { from.distanceTo(it) > HEADING_METRES } ?: places.last()
		val eighth = ((from.bearingTo(to) + 360f) % 360f / 45f).roundToInt() % 8
		val heading = app.getString(R.string.mine_step_head, app.resources.getStringArray(R.array.mine_headings)[eighth])
		return if (road == null) heading else app.getString(R.string.mine_step_along, heading, road)
	}

	/** One of the turns, as somebody beside the driver would tell it. */
	private inner class Told(route: RouteCalculationResult, direction: RouteDirectionInfo) {

		val turn: TurnType = direction.turnType ?: TurnType.straight()

		/** Off a motorway or the like. On a roundabout the exits are counted. */
		private val isExit = direction.exitInfo?.isEmpty == false && !turn.isRoundAbout
		private val exit = if (isExit) listed(direction.exitInfo?.ref) else null

		/** What stands on the sign: the numbers of the roads that it leads to, then the places. */
		private val towards = listOfNotNull(listed(direction.destinationRef), listed(direction.destinationName)).joinToString(", ").ifEmpty { null }

		/** The name of the road and its number, whichever there is. */
		val road: String? = roadOf(direction)

		private val isFerry = route.immutableAllSegments.getOrNull(direction.routePointOffset)?.getObject()?.route == "ferry"

		/** To which side it is the arrow says. */
		val what: String = when {
			isFerry -> if (road == null) app.getString(R.string.mine_step_ferry) else app.getString(R.string.mine_step_ferry_named, road)
			turn.isRoundAbout -> app.getString(R.string.mine_step_roundabout, ordinal(turn.exitOut))
			exit != null -> app.getString(R.string.mine_step_exit, exit)
			else -> app.getString(wordsOf(turn))
		}

		/** Nothing where [what] says it all. */
		val where: String? = if (isFerry) null else listOfNotNull(road, towards).joinToString(" · ").ifEmpty { null }

		val sign: String get() = listOfNotNull(exit?.let { app.getString(R.string.mine_step_exit_sign, it) }, where).joinToString(" · ").ifEmpty { what }

		val words: String get() {
			val onto = if (road == null || isFerry) what else app.getString(R.string.mine_step_onto, what, road)
			// Where a road parts in two, both can have the same name
			val isFork = turn.value == TurnType.KL || turn.value == TurnType.KR
			return if (towards == null || isFerry || road != null && !isFork) onto else app.getString(R.string.mine_step_towards, onto, towards)
		}

		private fun roadOf(direction: RouteDirectionInfo): String? {
			val name = listed(direction.streetName)
			// At an exit that is the road which one leaves
			val number = if (isExit) null else listed(direction.ref)
			return when {
				isExit && towards != null -> null
				name == null || number == null || number == name -> name ?: number
				else -> "$name ($number)"
			}
		}

		private fun listed(names: String?): String? = names?.replace(";", ", ")?.ifEmpty { null }
	}

	@StringRes
	private fun wordsOf(turn: TurnType): Int = when (turn.value) {
		TurnType.TL -> R.string.mine_step_left
		TurnType.TSLL -> R.string.mine_step_slight_left
		TurnType.TSHL -> R.string.mine_step_sharp_left
		TurnType.TR -> R.string.mine_step_right
		TurnType.TSLR -> R.string.mine_step_slight_right
		TurnType.TSHR -> R.string.mine_step_sharp_right
		TurnType.KL -> R.string.mine_step_keep_left
		TurnType.KR -> R.string.mine_step_keep_right
		TurnType.TU, TurnType.TRU -> R.string.mine_step_back
		else -> R.string.mine_step_on
	}

	/** "2nd", as a roundabout has its exits counted. */
	private fun ordinal(number: Int): String = when {
		number % 10 == 1 && number != 11 -> "${number}st"
		number % 10 == 2 && number != 12 -> "${number}nd"
		number % 10 == 3 && number != 13 -> "${number}rd"
		else -> "${number}th"
	}

	private companion object {
		const val HEADING_METRES = 15f
	}
}
