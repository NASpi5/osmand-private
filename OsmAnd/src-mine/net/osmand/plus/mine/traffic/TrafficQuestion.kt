package net.osmand.plus.mine.traffic

import net.osmand.data.LatLon
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** TomTom's two sets of services. They speak nearly alike, and nobody says which of them a key is for. */
internal enum class TomTomFamily {

	/** Its new map, made of what everybody may use, as ours is: its roads lie where ours do. */
	ORBIS,

	/** The one it has always had. */
	CLASSIC;

	/** Where the way from place to place is asked for; with "{places}" for them. */
	val routes: String get() = if (this == ORBIS) "/maps/orbis/routing/calculateRoute/{places}/json" else "/routing/1/calculateRoute/{places}/json"

	/** Where the pieces of the map with the traffic are; "{z}", "{x}" and "{y}" for which of them. */
	val tiles: String get() = if (this == ORBIS) "/maps/orbis/traffic/flow/vector/tile/{z}/{x}/{y}" else "/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf"

	/** What goes with each question for a way. */
	val withRoutes: List<Pair<String, String>> get() = if (this == ORBIS) listOf("apiVersion" to "2", "traffic" to "live") else listOf("traffic" to "true")

	/** And for a piece of the map: which way the cars go on a road that has a line for each of its sides is told only when asked for. */
	val withTiles: List<Pair<String, String>> get() = if (this == ORBIS) {
		listOf("apiVersion" to "2", "attributes" to "tags.road_category,tags.relative_speed,tags.left_hand_traffic,tags.road_closure,tags.part_of_two_way_road")
	} else {
		emptyList()
	}

	val other: TomTomFamily get() = if (this == ORBIS) CLASSIC else ORBIS
}

/** What routes are to keep away from, by TomTom's names. */
internal enum class Avoided(val key: String) { MOTORWAYS("motorways"), TOLLS("tollRoads"), FERRIES("ferries"), UNPAVED("unpavedRoads") }

/**
 * How long a way takes with the traffic. [way]: its outline, or only its two ends for the best way between them. [wantsFaster]: whether there is a faster way, too,
 * that goes along this one for the first [sharedSeconds]. [leaves] or [arrives]: not now but then.
 */
internal class TrafficQuestion(val way: List<LatLon>, val wantsFaster: Boolean = false, val sharedSeconds: Int = 0, val avoided: Set<Avoided> = emptySet(),
	val leaves: Date? = null, val arrives: Date? = null) {

	/** The two ends, as they stand in the address. */
	val places: String get() = listOf(way.first(), way.last()).joinToString(":") { "${degrees(it.latitude)},${degrees(it.longitude)}" }

	/** The rest of the address. [isLoose]: the way is taken as it is, with gaps and loops, where TomTom did not find it on its map. */
	fun asked(family: TomTomFamily, isLoose: Boolean = false): List<Pair<String, String>> = ArrayList<Pair<String, String>>().apply {
		addAll(family.withRoutes)
		add("travelMode" to "car")
		add("sectionType" to "traffic")
		add("extendedRouteRepresentation" to "travelTime")
		add("extendedRouteRepresentation" to "distance")
		if (isLoose) {
			add("reconstructionMode" to "track")
		}
		if (wantsFaster) {
			add("maxAlternatives" to "1")
			add("alternativeType" to "betterRoute")
			if (sharedSeconds > 0) {
				add("minDeviationTime" to sharedSeconds.toString())
			}
			avoided.forEach { add("avoid" to it.key) }
		}
		leaves?.let { add("departAt" to moment(it)) }
		arrives?.let { add("arriveAt" to moment(it)) }
	}

	/** What is sent along: the way. Null for the best way between its ends. */
	val body: String?
		get() {
			if (way.size <= 2) {
				return null
			}
			val points = JSONArray()
			way.forEach { points.put(JSONObject().put("latitude", degrees(it.latitude).toDouble()).put("longitude", degrees(it.longitude).toDouble())) }
			return JSONObject().put("supportingPoints", points).toString()
		}

	private companion object {
		/** To about a metre. */
		fun degrees(value: Double): String = String.format(Locale.US, "%.5f", value)

		fun moment(at: Date): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(at)
	}
}
