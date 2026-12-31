package net.osmand.plus.mine.directions

import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.util.MapUtils

/**
 * A way to go: its route, what it takes, and what tells it from the other ways: the road it runs along the
 * longest where the others do not go ([via]), and [spots] on such stretches, the middle of the longest first.
 * There are none until they are known, and no road either where none on the way has a name or a number.
 * Somebody has to be paid on the way ([hasTolls]), or a boat is part of it ([hasFerry]). [facts]: null until they are looked up. [mark]: what speaks for it, by bicycle.
 */
class RouteWay private constructor(val route: RouteCalculationResult, val via: String?, val spots: List<LatLon>, val hasTolls: Boolean = false, val hasFerry: Boolean = false,
	val facts: WayFacts? = null, val mark: WayMark? = null) {

	val metres: Int = route.wholeDistance

	private val rect by lazy(LazyThreadSafetyMode.PUBLICATION) {
		QuadRect(0.0, 0.0, 0.0, 0.0).also {
			for (place in route.immutableAllLocations) {
				MapUtils.insetLatLonRect(it, place.latitude, place.longitude)
			}
		}
	}

	/** Makes a part of the map as large as it takes for this way to be in it as well. West is left, north the top. */
	fun widen(part: QuadRect) {
		MapUtils.insetLatLonRect(part, rect.top, rect.left)
		MapUtils.insetLatLonRect(part, rect.bottom, rect.right)
	}

	/** Where it goes alone: from one place of the route to another, and how far that is. */
	private class Stretch(val from: Int, var to: Int, var metres: Float)

	companion object {

		/** The route as it came, before it is told from the others. */
		fun of(route: RouteCalculationResult) = RouteWay(route, null, emptyList())

		/**
		 * Tells the routes to one place apart. It looks at each stretch of road of each: not on the UI thread.
		 * [language] and [latin]: how the names of roads are to be written, as OsmAnd's map has them. [factsOf]: what else there is to know of each.
		 */
		fun tellApart(routes: List<RouteCalculationResult>, language: String, latin: Boolean, factsOf: (RouteCalculationResult) -> WayFacts? = { null }): List<RouteWay> {
			val roads = routes.map { route ->
				route.immutableAllSegments.mapNotNullTo(HashSet()) { it?.getObject()?.getId() }
			}
			val facts = routes.map(factsOf)
			val marks = if (isByBicycle(routes.first().appMode)) marksOf(facts.map { it?.roads }, facts.map { it?.climb?.metresUp }) else routes.map { null }
			return routes.mapIndexed { index, route ->
				describe(route, language, latin, facts[index], marks[index]) { road ->
					roads.withIndex().none { it.index != index && road in it.value }
				}
			}
		}

		private fun describe(route: RouteCalculationResult, language: String, latin: Boolean, facts: WayFacts?, mark: WayMark?,
			isOwn: (Long) -> Boolean): RouteWay {
			val places = route.immutableAllLocations
			val segments = route.immutableAllSegments
			// To each place from the one before it: how far, and whether no other route goes there
			val lengths = FloatArray(places.size)
			val own = BooleanArray(places.size)
			var whole = 0f
			var alone = 0f
			for (i in 1 until places.size) {
				lengths[i] = places[i - 1].distanceTo(places[i])
				whole += lengths[i]
				own[i] = segments.getOrNull(i)?.let { isOwn(it.getObject().getId()) } == true
				if (own[i]) {
					alone += lengths[i]
				}
			}
			if (alone < whole * LEAST_OWN) {
				own.fill(true)
			}

			val roads = segments.mapNotNullTo(LinkedHashSet()) { it?.getObject() }
			val names = HashMap<String, Float>()
			val numbers = HashMap<String, Float>()
			val stretches = ArrayList<Stretch>()
			for (i in 1 until places.size) {
				if (!own[i]) {
					continue
				}
				val stretch = stretches.lastOrNull()?.takeIf { it.to == i - 1 } ?: Stretch(i - 1, i - 1, 0f).also { stretches.add(it) }
				stretch.to = i
				stretch.metres += lengths[i]
				val segment = segments.getOrNull(i) ?: continue
				val road = segment.getObject()
				road.getName(language, latin)?.takeIf { it.isNotEmpty() }?.let {
					names[it] = (names[it] ?: 0f) + lengths[i]
				}
				road.getRef(language, latin, segment.isForwardDirection)?.substringBefore(';')?.trim()
					?.takeIf { it.isNotEmpty() }?.let {
						numbers[it] = (numbers[it] ?: 0f) + lengths[i]
					}
			}
			val longest = stretches.maxOfOrNull { it.metres } ?: 0f
			val spots = stretches.filter { it.metres >= longest * LONG_ENOUGH }.sortedByDescending { it.metres }.take(MOST_STRETCHES)
				.flatMap { stretch -> SHARES.mapNotNull { placeAt(places, lengths, stretch.from, stretch.to, stretch.metres * it) } }
			return RouteWay(route, roadOf(names, numbers), spots, hasTolls = roads.any { it.getValue("toll") == "yes" }, hasFerry = roads.any { it.route == "ferry" },
				facts, mark)
		}

		/** A road by its name, as people in a town know it, unless a number goes on for a good deal longer. */
		private fun roadOf(names: Map<String, Float>, numbers: Map<String, Float>): String? {
			val name = names.maxByOrNull { it.value }
			val number = numbers.maxByOrNull { it.value }
			return when {
				name == null -> number?.key
				number == null || name.value >= number.value * NAME_ENOUGH -> name.key
				else -> number.key
			}
		}

		/** The place so many metres along the stretch between two places of the route. */
		private fun placeAt(places: List<Location>, lengths: FloatArray, from: Int, to: Int,
			metres: Float): LatLon? {
			var left = metres
			for (i in from + 1..to) {
				if (lengths[i] > 0 && left <= lengths[i]) {
					val share = left / lengths[i]
					val a = places[i - 1]
					val b = places[i]
					return LatLon(a.latitude + (b.latitude - a.latitude) * share,
						a.longitude + (b.longitude - a.longitude) * share)
				}
				left -= lengths[i]
			}
			return null
		}

		/** What tells how long the way takes stands on one of these spots of a stretch, on the first that has room. */
		private val SHARES = listOf(0.5f, 0.3f, 0.7f, 0.15f, 0.85f)
		private const val LONG_ENOUGH = 0.3f
		private const val MOST_STRETCHES = 3
		/** Two routes with less than this of the way to themselves are told apart by all of it. */
		private const val LEAST_OWN = 0.05f
		/** A name that goes on for this much of the longest number's length is the better word for the road. */
		private const val NAME_ENOUGH = 0.6f
	}
}
