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

/** What there is to do at the next turn, and into which road or towards what. [turn] is null at the end of the way. */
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
			val turn = direction.turnType ?: TurnType.straight()
			val left = route.getDistanceFromPoint(direction.routePointOffset)
			if (index == turns.lastIndex && direction.distance == 0) {
				steps.add(Draft(arrive(destination), destination.ifEmpty { app.getString(R.string.mine_step_destination) }, null, place, 0, index, left))
			} else if (steps.isEmpty()) {
				val text = head(route, direction)
				steps.add(Draft(text, roadOf(direction) ?: text, TurnType.straight(), place, direction.distance, index, left))
			} else if (turn.isSkipToSpeak) {
				// A bend that needs no word is part of the step before it, as in OsmAnd's own list
				steps.last().metres += direction.distance
			} else {
				steps.add(Draft(words(turn, direction), roadOf(direction) ?: towards(direction) ?: whatOf(turn, direction), turn, place, direction.distance, index, left))
			}
		}
		return steps.map {
			RouteStep(it.text, it.sign, if (it.metres > 0) OsmAndFormatter.getFormattedDistance(it.metres.toFloat(), app) else "",
				it.turn, it.place, it.index, it.left)
		}
	}

	/** One of the turns of the [route] in a few words. [destination]: its name, or empty. */
	fun ahead(direction: RouteDirectionInfo, route: RouteCalculationResult, destination: String): StepAhead {
		if (direction === route.immutableAllDirections.lastOrNull() && direction.distance == 0) {
			return StepAhead(app.getString(R.string.mine_step_destination), destination.ifEmpty { null }, null)
		}
		val turn = direction.turnType ?: TurnType.straight()
		return StepAhead(whatOf(turn, direction), roadOf(direction) ?: towards(direction), turn)
	}

	private class Draft(val text: String, val sign: String, val turn: TurnType?, val place: LatLon, var metres: Int, val index: Int, val left: Int)

	private fun arrive(destination: String): String =
		if (destination.isEmpty()) app.getString(R.string.mine_step_arrive)
		else app.getString(R.string.mine_step_arrive_at, destination)

	/** The first step: which way to set off. */
	private fun head(route: RouteCalculationResult, direction: RouteDirectionInfo): String {
		val places = route.immutableAllLocations
		val from = places[direction.routePointOffset]
		// The first places of a route may lie within a stride of each other
		val to = places.asSequence().drop(direction.routePointOffset + 1)
			.firstOrNull { from.distanceTo(it) > HEADING_METRES } ?: places.last()
		val eighth = ((from.bearingTo(to) + 360f) % 360f / 45f).roundToInt() % 8
		val heading = app.getString(R.string.mine_step_head, app.resources.getStringArray(R.array.mine_headings)[eighth])
		val road = roadOf(direction) ?: return heading
		return app.getString(R.string.mine_step_along, heading, road)
	}

	private fun words(turn: TurnType, direction: RouteDirectionInfo): String {
		val what = whatOf(turn, direction)
		val road = roadOf(direction)
		val towards = towards(direction)
		return when {
			road != null -> app.getString(R.string.mine_step_onto, what, road)
			towards != null -> app.getString(R.string.mine_step_towards, what, towards)
			else -> what
		}
	}

	private fun whatOf(turn: TurnType, direction: RouteDirectionInfo): String {
		// To which side it is the arrow says
		val exit = direction.exitInfo?.ref?.replace(";", ", ")
		return when {
			turn.isRoundAbout -> app.getString(R.string.mine_step_roundabout, ordinal(turn.exitOut))
			!exit.isNullOrEmpty() -> app.getString(R.string.mine_step_exit, exit)
			else -> app.getString(wordsOf(turn))
		}
	}

	private fun towards(direction: RouteDirectionInfo): String? = direction.destinationName?.replace(";", ", ")?.ifEmpty { null }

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

	/** The name of the road and its number, whichever there is. */
	private fun roadOf(direction: RouteDirectionInfo): String? {
		val name = direction.streetName?.replace(";", ", ").orEmpty()
		val number = direction.ref?.replace(";", ", ").orEmpty()
		return when {
			name.isEmpty() -> number.ifEmpty { null }
			number.isEmpty() || number == name -> name
			else -> "$name ($number)"
		}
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
