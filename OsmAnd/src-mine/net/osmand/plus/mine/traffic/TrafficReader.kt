package net.osmand.plus.mine.traffic

import net.osmand.data.LatLon
import org.json.JSONException
import org.json.JSONObject

/** How the cars get on where they do not as they could. */
enum class Flow { SLOW, HEAVY, STANDING, CLOSED }

/** When one is so many metres along the way. */
internal class Mark(val metres: Double, val seconds: Double)

/** The cars are held up from one point of the way to another. */
internal class ToldJam(val from: Int, val to: Int, val flow: Flow, val delay: Int)

/**
 * A way as TomTom tells it. [seconds]: how long it takes. [delay]: how much of that is due to the traffic of this moment. [usual]: how long it takes at
 * such an hour as a rule, where that is told. [marks]: at least its start and its end.
 */
internal class ToldWay(val points: List<LatLon>, val metres: Double, val seconds: Int, val delay: Int, val usual: Int?, val marks: List<Mark>, val jams: List<ToldJam>)

/** Reads what TomTom answers to a [TrafficQuestion]: both sets of its services write it alike. */
internal class TrafficReader {

	/** The way that was asked about first, and then what is better. */
	@Throws(JSONException::class)
	fun read(answer: JSONObject): List<ToldWay> {
		val routes = answer.optJSONArray("routes") ?: return emptyList()
		return (0 until routes.length()).mapNotNull { wayOf(routes.getJSONObject(it)) }
	}

	private fun wayOf(route: JSONObject): ToldWay? {
		val points = ArrayList<LatLon>()
		val legs = route.getJSONArray("legs")
		for (i in 0 until legs.length()) {
			val told = legs.getJSONObject(i).optJSONArray("points") ?: continue
			for (j in 0 until told.length()) {
				val point = told.getJSONObject(j)
				points += LatLon(point.getDouble("latitude"), point.getDouble("longitude"))
			}
		}
		if (points.size < 2) {
			return null
		}
		val summary = route.getJSONObject("summary")
		val metres = summary.getDouble("lengthInMeters")
		val seconds = summary.getInt("travelTimeInSeconds")
		val usual = summary.optInt("historicTrafficTravelTimeInSeconds", 0).takeIf { it > 0 }
		return ToldWay(points, metres, seconds, summary.optInt("trafficDelayInSeconds", 0).coerceIn(0, seconds), usual, marksOf(route, points, metres, seconds), jamsOf(route, points.lastIndex))
	}

	/** Without any but the start and the end one goes as fast all the way. */
	private fun marksOf(route: JSONObject, points: List<LatLon>, metres: Double, seconds: Int): List<Mark> {
		val marks = arrayListOf(Mark(0.0, 0.0))
		val progress = route.optJSONArray("progress")
		if (progress != null) {
			val way by lazy(LazyThreadSafetyMode.NONE) { MeasuredWay(points) }
			for (i in 0 until progress.length()) {
				val mark = progress.getJSONObject(i)
				val passed = mark.optDouble("travelTimeInSeconds", Double.NaN)
				val at = mark.optInt("pointIndex", -1)
				val far = mark.optDouble("distanceInMeters", Double.NaN).takeIf { !it.isNaN() } ?: if (at in points.indices) way.metres[at] else continue
				if (!passed.isNaN() && far > marks.last().metres && far < metres && passed >= marks.last().seconds && passed <= seconds) {
					marks += Mark(far, passed)
				}
			}
		}
		marks += Mark(metres, seconds.toDouble())
		return marks
	}

	private fun jamsOf(route: JSONObject, last: Int): List<ToldJam> {
		val sections = route.optJSONArray("sections") ?: return emptyList()
		return (0 until sections.length()).mapNotNull { i ->
			val section = sections.getJSONObject(i)
			val from = section.optInt("startPointIndex", -1)
			val to = section.optInt("endPointIndex", -1)
			val flow = if (section.optString("sectionType").equals("traffic", ignoreCase = true)) flowOf(section) else null
			if (flow == null || from < 0 || to <= from || to > last) null else ToldJam(from, to, flow, section.optInt("delayInSeconds", 0))
		}
	}

	private fun flowOf(section: JSONObject): Flow? {
		val kind = section.optString("simpleCategory").uppercase()
		return when (section.optInt("magnitudeOfDelay", 0)) {
			1 -> Flow.SLOW
			2 -> Flow.HEAVY
			3 -> Flow.STANDING
			// Nobody knows for how long: a road that is closed, as a rule
			4 -> if (kind == "JAM") Flow.STANDING else Flow.CLOSED
			else -> when (kind) {
				"ROAD_CLOSURE" -> Flow.CLOSED
				"JAM" -> Flow.SLOW
				// People work beside the road, and nobody has to wait for them
				else -> null
			}
		}
	}
}
