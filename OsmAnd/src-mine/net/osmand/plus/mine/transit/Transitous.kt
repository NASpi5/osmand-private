package net.osmand.plus.mine.transit

import android.content.Context
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.clientName
import net.osmand.plus.mine.patience
import net.osmand.util.MapUtils
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Transitous plans trips outside London: volunteers run it, on the timetables and the live times that the operators of some
 * ninety countries publish. It costs nothing, and wants an app to be open source, to say its name, its version and how to
 * reach its makers, and to send no more than some hundred questions a day.
 *
 * It gets the start and the end of a trip for which one looks at the directions, and the stops that one looks at. Our settings page says so and has
 * the switch. Once that is off, the card of public transport and the sheet of a stop say who could tell, and have a button.
 */
class Transitous(private val app: OsmandApplication) : JourneySource {

	/** At which ends somebody had to drive on the trip that was asked for last: that is not asked for all over again with every news of it. */
	private class Known(val from: LatLon, val to: LatLon, val time: TripTime, val wish: TransitWish, val ends: Set<TripEnd>, val since: Long) {
		fun isFor(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish): Boolean = wish == this.wish && time.at == this.time.at && time.arriving == this.time.arriving &&
			MapUtils.getDistance(from, this.from) < SAME_M && MapUtils.getDistance(to, this.to) < SAME_M
	}

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
	private val reader = TransitousReader()

	@Volatile
	private var known: Known? = null

	override val stops: StopSource by lazy { TransitousStops(this, reader) }

	var isOn: Boolean
		get() = preferences.getBoolean(ON, true)
		set(on) = preferences.edit().putBoolean(ON, on).apply()

	/** Of most places somebody has put a timetable there. Where not, it finds no journey. */
	override fun covers(place: LatLon): Boolean = true

	@Throws(IOException::class)
	override fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, isWanted: () -> Boolean): List<Journey> {
		if (!isOn) {
			return emptyList()
		}
		// Of a stop with a drive to it hardly any timetable says that one gets into its buses without a step
		val isStepFree = wish.route == RouteWish.STEP_FREE
		fun driven(ends: Set<TripEnd>) = journeys(from, to, time, wish, LONGEST_WALK_S, isUnsure = isStepFree, driven = ends)
		if (wish.driven.isNotEmpty()) {
			return driven(wish.driven)
		}
		val others = when (wish.route) {
			// It knows no wish for less walking, but how far one walks at most to the first stop and from the last
			RouteWish.LESS_WALKING -> journeys(from, to, time, wish, SHORT_WALK_S).ifEmpty { journeys(from, to, time, wish, LONGEST_WALK_S) }
			// Then it takes only what the timetable says one gets into without a step, and few timetables say that of anything. Without that the
			// walks are still without steps
			RouteWish.STEP_FREE -> journeys(from, to, time, wish, LONGEST_WALK_S)
				.ifEmpty { journeys(from, to, time, wish, LONGEST_WALK_S, isUnsure = true) }
			else -> journeys(from, to, time, wish, LONGEST_WALK_S)
		}
		// Nobody takes a car to a stop for a short trip: one would go all of it by that car
		if (wish.isOnFoot || MapUtils.getDistance(from, to) < LEAST_DRIVEN_M) {
			return others
		}
		val now = System.currentTimeMillis()
		val before = known?.takeIf { it.isFor(from, to, time, wish) && now - it.since < KNOWN_MS }
		val drives = Drives(before?.ends, isWanted, ::driven)
		val found = if (others.isEmpty()) drives.all() else drives.better(others, time, now)
		drives.ends?.let { ends -> known = Known(from, to, time, wish, ends, if (ends == before?.ends) before.since else now) }
		return found + others
	}

	/** [driven]: at which ends somebody may drive too. */
	private fun journeys(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, walk: Int, isUnsure: Boolean = false, driven: Set<TripEnd> = emptySet()): List<Journey> {
		val wanted = StringBuilder("fromPlace=").append(point(from)).append("&toPlace=").append(point(to)).append("&numItineraries=").append(MOST)
		for (end in TripEnd.entries) {
			val name = if (end == TripEnd.START) FROM else TO
			wanted.append("&max").append(name).append("TransitTime=").append(if (end in driven) LONGEST_DRIVE_S else walk)
			if (end in driven) {
				wanted.append('&').append(name.lowercase(Locale.US)).append("TransitModes=WALK,CAR_DROPOFF")
			}
		}
		wanted.append("&transitModes=").append(wish.rides.flatMap { it.transitous }.ifEmpty { RIDES }.joinToString(","))
		if (wish.route == RouteWish.STEP_FREE) {
			// Where it does not look for the ways between two rides either, it has times for these that only somebody quick on foot can keep
			wanted.append("&pedestrianProfile=WHEELCHAIR").append(if (isUnsure) "&transferTimeFactor=$SLOW" else "&useRoutedTransfers=true")
		}
		time.at?.let { wanted.append("&time=").append(format(ASKED, it)).append("&arriveBy=").append(time.arriving) }
		val isStepFree = wish.route == RouteWish.STEP_FREE
		return reader.objects(ask(JOURNEYS, wanted.toString()).optJSONArray("itineraries")).mapNotNull { reader.parseJourney(it, isUnsure, isStepFree) }
	}

	/** It gives all it has at once. */
	override fun others(from: LatLon, to: LatLon, time: TripTime, wish: TransitWish, known: List<Journey>, count: Int): List<Journey>? = null

	/** They are among the journeys, live where the operator says so: asking again is asking for those. */
	override fun departures(ride: Leg): List<Departure>? = null

	/** What it answers to one of its questions. Nothing is sent while it is switched off. */
	@Throws(IOException::class)
	internal fun ask(question: String, wanted: String): JSONObject {
		if (!isOn) {
			throw IOException("Transitous is off")
		}
		val server = preferences.getString(ADDRESS, null)?.substringBeforeLast('/') ?: SERVER
		val connection = URL("$server/$question?$wanted").openConnection() as HttpURLConnection
		connection.connectTimeout = patience(TIMEOUT_MS)
		connection.readTimeout = patience(TIMEOUT_MS)
		connection.setRequestProperty("Accept", "application/json")
		connection.setRequestProperty("User-Agent", clientName(app))
		val code = connection.responseCode
		if (code != HttpURLConnection.HTTP_OK) {
			connection.errorStream?.use { it.readBytes() }
			throw SourceException(code)
		}
		val text = connection.inputStream.bufferedReader().use { it.readText() }
		return try {
			JSONObject(text)
		} catch (e: JSONException) {
			throw IOException(e)
		}
	}

	internal fun point(place: LatLon): String = String.format(Locale.US, "%.5f,%.5f", place.latitude, place.longitude)

	private fun format(pattern: String, at: Date): String =
		SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(at)

	companion object {
		/** Who gives it its timetables. It asks for that to be shown. */
		const val SOURCES = "https://transitous.org/sources/"
		/** What it is, in its own words. */
		const val ABOUT = "https://transitous.org/"
		/** Where the wishes of [TransitOptions] are kept too. */
		const val PREFERENCES = "mapsand_transit"
		private const val ON = "transitous"
		/** Another address in place of Transitous' own, that of its journeys: only the test writes one, which has a server of its own. */
		private const val ADDRESS = "address"
		private const val SERVER = "https://api.transitous.org/api/v6"
		private const val JOURNEYS = "plan"
		private const val TIMEOUT_MS = 20_000
		/** Several for each way to go: the later ones are its next departures. */
		private const val MOST = 10
		private const val LONGEST_WALK_S = 1500
		private const val SHORT_WALK_S = 480
		/** In the country that is some thirty kilometres. */
		private const val LONGEST_DRIVE_S = 1800
		private const val LEAST_DRIVEN_M = 30_000.0
		private const val KNOWN_MS = 20 * 60_000L
		/** An end that has moved no more than this is the same one. */
		private const val SAME_M = 150.0
		/** All but planes: it knows few of them, and nothing of the hour or two before one leaves that somebody has to be there. */
		private val RIDES = listOf("TRAM", "FERRY", "BUS", "COACH", "RAIL", "ODM", "RIDE_SHARING", "FUNICULAR", "AERIAL_LIFT", "OTHER")
		/** What it calls the two ends in its questions: the ways before all rides, and after them. */
		private const val FROM = "Pre"
		private const val TO = "Post"
		/** So many times as long as it says a change takes is the pace of a wheelchair, as it has that for the first walk and the last. */
		private const val SLOW = 2.5
		private const val ASKED = "yyyy-MM-dd'T'HH:mm:ss'Z'"
	}
}
