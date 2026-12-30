package net.osmand.plus.mine.ways

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.PLAIN_CLIENT_NAME
import net.osmand.plus.mine.directions.Pace
import net.osmand.plus.mine.traffic.avoidedBy
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.MissingMapsCalculationResult
import net.osmand.router.MissingMapsCalculator
import net.osmand.router.RouteCalculationProgress
import net.osmand.router.RouteSegmentResult
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.function.Supplier

/**
 * Ways by road for the trips that the phone finds none for itself, which are those over parts of the world that it has no map of. FOSSGIS, the German association for
 * OpenStreetMap, has a server for that, on which the program Valhalla works them out for everybody. It costs nothing and wants no key, but to know which app asks, and no more than a
 * question a second.
 *
 * It gets the start, the end and the stops of a trip, so it is off until the owner of the phone turns it on: where the directions say why there is no way they have the button, and our
 * settings have the switch. The phone always looks first, and what it finds is not asked for.
 */
class OnlineWays(private val app: OsmandApplication) {

	/** Why there is no way from there either. [isPassing]: it may be there in a minute. */
	enum class Failure(@StringRes val title: Int, @StringRes val about: Int, val isPassing: Boolean = true) {
		NO_CONNECTION(R.string.mine_ways_no_connection, R.string.mine_ways_no_connection_about),
		NO_ANSWER(R.string.mine_ways_no_answer, R.string.mine_ways_no_answer_about),
		NO_WAY(R.string.mine_ways_none, R.string.mine_ways_none_about, false),
		TOO_FAR(R.string.mine_ways_too_far, R.string.mine_ways_too_far_about, false),
		NOT_UNDERSTOOD(R.string.mine_ways_not_understood, R.string.mine_ways_not_understood_about)
	}

	private class WayException(val failure: Failure, reason: String, val isPassing: Boolean = false) : IOException(reason)

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** By the mode that somebody wants to go by: where to, and what went wrong. */
	private val failures = ConcurrentHashMap<String, Pair<LatLon, Failure>>()

	private var askedAt = 0L

	var isOn: Boolean
		get() = preferences.getBoolean(ON, false)
		set(on) = preferences.edit().putBoolean(ON, on).apply()

	/**
	 * The route of a trip: what the [phone] finds, and else what the server answers. [mayAsk]: somebody is planning that trip or is on it. A place that is only looked at stays on the
	 * phone. On the thread of all routes.
	 */
	fun find(params: RouteCalculationParams, mayAsk: Boolean, phone: Supplier<RouteCalculationResult>): RouteCalculationResult {
		if (answerOf(params.previousToRecalculate) != null) {
			// The router would look for its roads on the phone's maps
			params.previousToRecalculate = null
		}
		val found = phone.get()
		val key = params.mode.stringKey
		val progress = params.calculationProgress
		if (found.isCalculated || !mayAsk || !isOn || progress.isCancelled) {
			if (found.isCalculated) {
				failures.remove(key)
			}
			return found
		}
		val question = questionFor(params) ?: return found
		val lacking = found.missingMapsCalculationResult
		// OsmAnd reads these while it waits, and would put its card with the missing maps on the sheet
		progress.missingMapsCalculationResult = null
		progress.resetFastRoutingStatus()
		val began = SystemClock.elapsedRealtime()
		val failure = try {
			val route = routeOf(read(ask(question, progress), params.leftSide).first(), params)
			answerOf(route)?.phone = lacking?.missingMapsRoutingContext
			LOG.info("Way online: ${answerOf(route)?.ways?.size} in ${SystemClock.elapsedRealtime() - began} ms")
			failures.remove(key)
			return route
		} catch (e: WayException) {
			LOG.info("Way online: ${e.failure}, ${e.message}")
			e.failure
		} catch (e: IOException) {
			// Not its message: that can have an address in it
			LOG.info("Way online: ${e.javaClass.simpleName}")
			Failure.NO_CONNECTION
		} catch (e: InterruptedException) {
			return found
		}
		if (app.routingHelper.isFollowingMode) {
			// Without a word of maps: OsmAnd keeps the route that is followed then, and tries again
			return RouteCalculationResult(app.getString(failure.title))
		}
		failures[key] = params.end to failure
		return found
	}

	/** Why the server has no way to that place by that mode, the last time that it was asked. */
	fun failureOf(mode: ApplicationMode, end: LatLon): Failure? = failures[mode.stringKey]?.takeIf { it.first == end }?.second

	/** Whether the phone could ask for one by that mode. */
	fun canFind(mode: ApplicationMode): Boolean = meansOf(mode) != null

	/** As the crow flies, which is less than it is by road. */
	fun mostMetres(mode: ApplicationMode): Float = meansOf(mode)?.mostMetres?.toFloat() ?: 0f

	/** The way is from there. */
	fun hasTold(route: RouteCalculationResult): Boolean = answerOf(route) != null

	/** The other ways to go that came with a way from there. Null for one that the phone has found itself. */
	internal fun others(route: RouteCalculationResult, end: LatLon, most: Int): List<RouteCalculationResult>? {
		val answer = answerOf(route) ?: return null
		val params = RouteCalculationParams()
		params.ctx = app
		params.mode = route.appMode
		params.start = route.immutableAllLocations.first()
		params.end = end
		return answer.ways.filter { it.firstOrNull() !== route.immutableAllSegments.first() }.take(most).mapNotNull { roads ->
			RouteCalculationResult(roads, params, null, null, true).takeIf { it.isCalculated }
		}
	}

	/**
	 * The maps that the phone would need to find a way from there itself: none is missing, or null, for all others. OsmAnd guesses them along a straight line as long as there is no way; here
	 * they are those that the way leads through. Reads the outlines of all regions: not on the UI thread.
	 */
	fun mapsFor(route: RouteCalculationResult): MissingMapsCalculationResult? {
		val context = answerOf(route)?.phone ?: return null
		val places = ArrayList<LatLon>()
		var far = 0f
		var before = route.immutableAllLocations.first()
		val start = LatLon(before.latitude, before.longitude)
		for (place in route.immutableAllLocations) {
			far += before.distanceTo(place)
			before = place
			if (far >= MAP_STEP_M) {
				places.add(LatLon(place.latitude, place.longitude))
				far = 0f
			}
		}
		places.add(LatLon(before.latitude, before.longitude))
		// That of the route is what OsmAnd looks at to see how it goes
		context.calculationProgress = RouteCalculationProgress()
		return try {
			MissingMapsCalculator(app.regions).checkIfThereAreMissingMaps(context, start, places, false)
			context.calculationProgress.missingMapsCalculationResult
		} catch (e: IOException) {
			LOG.error("The maps for a way are not known", e)
			null
		}
	}

	private fun answerOf(route: RouteCalculationResult?): ToldRegion? = route?.immutableAllSegments?.firstOrNull()?.getObject()?.region as? ToldRegion

	private fun questionFor(params: RouteCalculationParams): WayQuestion? {
		val start = params.start ?: return null
		val end = params.end ?: return null
		val mode = params.mode
		val means = meansOf(mode) ?: return null
		if (params.gpxRoute != null || params.gpxFile != null || params.inPublicTransportMode) {
			return null
		}
		val stops = params.intermediates.orEmpty()
		val here = params.currentLocation ?: start
		val speed = app.settings.DEFAULT_SPEED
		return WayQuestion(means, listOf(LatLon(start.latitude, start.longitude)) + stops + end,
			heading = if (means != Means.FOOT && here.hasSpeed() && here.speed > MOVING_M_S && here.hasBearing()) here.bearing else null,
			avoided = app.settings.avoidedBy(mode),
			isShortest = !params.fast,
			pace = when {
				means == Means.CAR -> null
				speed.isSetForMode(mode) -> speed.getModeValue(mode).toDouble()
				else -> Pace.onFlat(means == Means.BICYCLE)
			},
			// On the way nobody chooses
			others = if (app.routingHelper.isFollowingMode) 0 else MOST_OTHERS)
	}

	private fun meansOf(mode: ApplicationMode): Means? = when {
		mode.routeService != RouteService.OSMAND || mode.isDerivedRoutingFrom(ApplicationMode.TRUCK) -> null
		mode.isDerivedRoutingFrom(ApplicationMode.CAR) -> Means.CAR
		mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> Means.BICYCLE
		mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> Means.FOOT
		else -> null
	}

	private fun routeOf(roads: List<RouteSegmentResult>, params: RouteCalculationParams): RouteCalculationResult {
		val route = RouteCalculationResult(roads, params, null, null, true)
		if (!route.isCalculated) {
			throw WayException(Failure.NOT_UNDERSTOOD, "no route of it")
		}
		return route
	}

	private fun read(answer: String, isLeftSide: Boolean): List<List<RouteSegmentResult>> = try {
		WayReader(isLeftSide).read(JSONObject(answer))
	} catch (e: JSONException) {
		throw WayException(Failure.NOT_UNDERSTOOD, "no answer that can be read")
	} catch (e: RuntimeException) {
		LOG.error("A way that is none", e)
		throw WayException(Failure.NOT_UNDERSTOOD, "no way")
	}.ifEmpty { throw WayException(Failure.NO_WAY, "none") }

	/** Asks on a thread of its own: whoever waits for the route may want another one before the answer is there. */
	private fun ask(question: WayQuestion, progress: RouteCalculationProgress): String {
		if (question.isTooFar) {
			throw WayException(Failure.TOO_FAR, "farther than it plans")
		}
		repeat(TRIES) { again ->
			while (SystemClock.elapsedRealtime() - askedAt < if (again == 0) REST_MS else AGAIN_MS) {
				stopIf(progress)
				Thread.sleep(LOOK_MS)
			}
			askedAt = SystemClock.elapsedRealtime()
			val connection = URL(preferences.getString(ADDRESS, null) ?: SERVER).openConnection() as HttpURLConnection
			val answer = FutureTask { send(connection, question.write()) }
			Thread(answer, "Way online").start()
			while (true) {
				try {
					return answer.get(LOOK_MS, TimeUnit.MILLISECONDS)
				} catch (e: TimeoutException) {
					if (progress.isCancelled) {
						connection.disconnect()
					}
					stopIf(progress)
				} catch (e: ExecutionException) {
					val cause = e.cause
					if (cause is WayException && cause.isPassing && again < TRIES - 1) {
						break
					}
					throw cause as? IOException ?: WayException(Failure.NOT_UNDERSTOOD, cause?.javaClass?.simpleName.orEmpty())
				}
			}
		}
		throw WayException(Failure.NO_ANSWER, "asked often enough")
	}

	private fun stopIf(progress: RouteCalculationProgress) {
		if (progress.isCancelled) {
			throw InterruptedException()
		}
	}

	/** The places are in what is sent, and not in the address, which a server writes down. */
	private fun send(connection: HttpURLConnection, question: String): String {
		connection.requestMethod = "POST"
		connection.doOutput = true
		connection.connectTimeout = CONNECT_MS
		connection.readTimeout = READ_MS
		connection.setRequestProperty("Content-Type", "application/json")
		connection.setRequestProperty("Accept", "application/json")
		connection.setRequestProperty("User-Agent", PLAIN_CLIENT_NAME)
		// Valhalla's makers ask every app to say in this which one it is
		connection.setRequestProperty("X-Client-Id", CLIENT)
		connection.outputStream.use { it.write(question.toByteArray()) }
		val code = connection.responseCode
		if (code == HttpURLConnection.HTTP_OK) {
			return connection.inputStream.bufferedReader().use { it.readText() }
		}
		val reason = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
		val number = try {
			JSONObject(reason).optInt("error_code")
		} catch (e: JSONException) {
			0
		}
		throw WayException(when {
			number == PATH_TOO_LONG -> Failure.TOO_FAR
			number in NO_ROAD_THERE -> Failure.NO_WAY
			code in BUSY || code >= HttpURLConnection.HTTP_INTERNAL_ERROR -> Failure.NO_ANSWER
			else -> Failure.NOT_UNDERSTOOD
		}, "$code $number", isPassing = number == 0 && code in BUSY)
	}

	companion object {
		private val LOG = PlatformUtil.getLog(OnlineWays::class.java)

		/** Who runs the server, and how it is to be used. */
		const val ABOUT = "https://routing.openstreetmap.de/about.html"

		private const val SERVER = "https://valhalla1.openstreetmap.de/route"
		private const val CLIENT = "mapsand"
		private const val PREFERENCES = "mapsand_ways"
		private const val ON = "on"
		/** Another in place of the server: only the test writes one, which has a server of its own. */
		private const val ADDRESS = "address"

		private const val CONNECT_MS = 10_000
		private const val READ_MS = 20_000
		private const val LOOK_MS = 50L
		/** At least so long from one question to the next, and to the same once more when the server had too much to do. */
		private const val REST_MS = 1100L
		private const val AGAIN_MS = 2500L
		private const val TRIES = 2
		private const val MOST_OTHERS = 2
		private const val MOVING_M_S = 2.5f
		private const val MAP_STEP_M = 12_000f

		private val BUSY = setOf(429, 502, 503, 504)
		/** Of Valhalla's own numbers. */
		private const val PATH_TOO_LONG = 154
		private val NO_ROAD_THERE = setOf(170, 171, 442)
	}
}
