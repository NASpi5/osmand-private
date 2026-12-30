package net.osmand.plus.mine.ways

import net.osmand.data.LatLon
import net.osmand.plus.mine.traffic.Avoided
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** How somebody travels, by the service's name for it, and how far it plans that at most, along the way. */
internal enum class Means(val costing: String, val mostMetres: Double) {
	CAR("auto", 1_500_000.0),
	BICYCLE("bicycle", 500_000.0),
	FOOT("pedestrian", 250_000.0)
}

/**
 * A question for a way by road: from the first of the [places] by all others to the last one. That, how one travels and what is to be avoided is all that it has.
 */
internal class WayQuestion(
	val means: Means,
	val places: List<LatLon>,
	/** Which way one goes already, in degrees from north: nobody turns round on a motorway. Null for who stands. */
	val heading: Float? = null,
	val avoided: Set<Avoided> = emptySet(),
	/** No stairs if that can be, and no border. */
	val avoidsStairs: Boolean = false,
	val avoidsBorders: Boolean = false,
	/** The fewest kilometres instead of the least time. */
	val isShortest: Boolean = false,
	/** On foot or by bicycle on a flat road, in metres a second. */
	val pace: Double? = null,
	/** Of a car that is no usual one: "height", "width" and "length" in metres, "weight" in tonnes. */
	val size: Map<String, Double> = emptyMap(),
	/** So many other ways to go are wanted beside the best one. */
	val others: Int = 0
) {
	/** As the crow flies. It is longer by road. */
	val isTooFar: Boolean get() = places.zipWithNext { a, b -> MapUtils.getDistance(a, b) }.sum() > means.mostMetres

	/** As the service, Valhalla, reads it. */
	fun write(): String {
		val stops = JSONArray()
		for ((index, place) in places.withIndex()) {
			val stop = JSONObject().put("lat", rounded(place.latitude)).put("lon", rounded(place.longitude)).put("type", "break")
			if (index == 0 && heading != null) {
				stop.put("heading", ((heading.roundToInt() % 360) + 360) % 360).put("heading_tolerance", EITHER_SIDE)
			}
			stops.put(stop)
		}
		val question = JSONObject().put("locations", stops).put("costing", means.costing).put("costing_options", JSONObject().put(means.costing, options()))
			.put("units", "kilometers").put("directions_type", "maneuvers").put("turn_lanes", true)
		if (others > 0 && places.size == 2) {
			// By a stop on the way it knows of one way only
			question.put("alternates", others)
		}
		return question.toString()
	}

	private fun options(): JSONObject {
		val options = JSONObject()
		if (Avoided.FERRIES in avoided) {
			options.put("use_ferry", 0)
		}
		if (isShortest && means == Means.CAR) {
			options.put("use_distance", AS_MUCH_AS_TIME)
		} else if (isShortest && avoided.isEmpty() && !avoidsStairs && !avoidsBorders) {
			// This one makes it forget all other wishes
			options.put("shortest", true)
		}
		if (means != Means.FOOT) {
			// It counts ten minutes for each border. As a reason to stay in a country that is good, as a time it is wrong at most of them
			options.put("country_crossing_cost", 0).put("country_crossing_penalty", if (avoidsBorders) NEVER_S else BORDER_S)
		}
		when (means) {
			Means.CAR -> {
				size.forEach { (name, much) -> options.put(name, much) }
				if (Avoided.TOLLS in avoided) {
					options.put("use_tolls", 0)
				}
				if (Avoided.MOTORWAYS in avoided) {
					options.put("use_highways", 0)
				}
				if (Avoided.UNPAVED in avoided) {
					options.put("exclude_unpaved", true)
				}
			}
			Means.BICYCLE -> {
				pace?.let { options.put("cycling_speed", kilometresAnHour(it)) }
				if (Avoided.UNPAVED in avoided) {
					options.put("avoid_bad_surfaces", HARDLY_EVER)
				}
				if (avoidsStairs) {
					options.put("steps_factor", STAIRS_FACTOR)
				}
			}
			Means.FOOT -> {
				pace?.let { options.put("walking_speed", kilometresAnHour(it)) }
				if (Avoided.UNPAVED in avoided) {
					options.put("use_tracks", 0)
				}
				if (avoidsStairs) {
					options.put("step_penalty", STAIRS_S)
				}
			}
		}
		return options
	}

	private fun kilometresAnHour(pace: Double) = (pace * 36).roundToInt() / 10.0

	/** To a metre. More of a place is nobody's business. */
	private fun rounded(degrees: Double) = Math.round(degrees * 1e5) / 1e5

	private companion object {
		/** Roads that go so far to the left or the right of where one goes are the one that one is on. */
		const val EITHER_SIDE = 60
		const val BORDER_S = 600
		/** The most that it takes. */
		const val NEVER_S = 43_200
		const val AS_MUCH_AS_TIME = 0.5
		/** 1 forbids such roads, also those that somebody lives at. */
		const val HARDLY_EVER = 0.9
		/** One goes a long way round for a flight of stairs, and takes it where there is no other way. */
		const val STAIRS_S = 3600
		const val STAIRS_FACTOR = 1000
	}
}
