package net.osmand.plus.mine.ways

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.BackOnline
import net.osmand.plus.mine.PLAIN_CLIENT_NAME
import net.osmand.plus.mine.directions.Pace
import net.osmand.plus.mine.isShutOut
import net.osmand.plus.mine.isTooSlow
import net.osmand.plus.mine.patience
import net.osmand.plus.mine.traffic.avoidedBy
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.GeneralRouter
import net.osmand.router.MissingMapsCalculationResult
import net.osmand.router.MissingMapsCalculator
import net.osmand.router.RouteCalculationProgress
import net.osmand.router.RouteSegmentResult
import net.osmand.router.RoutingContext
import net.osmand.util.MapUtils
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Supplier

/**
 * Ways by road for the trips that the phone finds none for itself, which are those over parts of the world that it has no map of. FOSSGIS, the German association for
 * OpenStreetMap, has a server for that, on which the program Valhalla works them out for everybody. It costs nothing and wants no key, but to know which app asks, and no more than a
 * question a second.
 *
 * Who wants to go somewhere wants to get there, so nobody is asked first. The server gets the start, the end and the stops of such a trip, and of no other: the phone always looks first, and
 * what it finds is not asked for. Our settings say so and have the switch, and once that is off the directions have a button where they say why there is no way.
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

	/** The trip that the server had no way for. */
	private class Missed(val start: LatLon, val stops: List<LatLon>, val end: LatLon, val failure: Failure) {

		/** Whether it is of no use to ask for that one: OsmAnd tries again by itself all the time, as long as it has no route. */
		fun saysAll(params: RouteCalculationParams): Boolean = !failure.isPassing && params.onlyStartPointChanged && params.end == end && params.intermediates.orEmpty() == stops
			&& MapUtils.getDistance(start, params.start.latitude, params.start.longitude) < STILL_THERE_M
	}

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

	/** By the mode that somebody wants to go by: where to, and what went wrong. */
	private val failures = ConcurrentHashMap<String, Missed>()

	/** Somebody is on the way without one because the server could not be asked. OsmAnd tries again every two minutes in the end, which is long at a crossing. */
	private val backOnline = BackOnline(app, null, ::findMissed)

	private var askedAt = 0L

	/** That of the route for which the server may still be asked. */
	@Volatile
	private var looking: RouteCalculationProgress? = null

	var isOn: Boolean
		get() = preferences.getBoolean(ON, true)
		set(on) {
			preferences.edit().putBoolean(ON, on).apply()
			if (!on) {
				// One from there would lead into a trip that nobody finds the next way for
				app.routingHelper.forgetKnownRoutes()
			}
		}

	/**
	 * The route of a trip: what the [phone] finds, and else what the server answers. [mayAsk]: somebody is planning that trip or is on it. A place that is only looked at stays on the
	 * phone. On the thread of all routes.
	 */
	fun find(params: RouteCalculationParams, mayAsk: Boolean, phone: Supplier<RouteCalculationResult>): RouteCalculationResult {
		if (answerOf(params.previousToRecalculate) != null) {
			// The router would look for its roads on the phone's maps
			params.previousToRecalculate = null
		}
		val progress = params.calculationProgress
		val question = if (mayAsk && isOn) questionFor(params) else null
		looking = progress.takeIf { question != null }
		try {
			val found = phone.get()
			return if (found.isCalculated || !mayAsk || progress.isCancelled) found.also { if (it.isCalculated) failures.remove(params.mode.stringKey) } else beyond(found, question, params)
		} finally {
			looking = null
		}
	}

	private fun findMissed() {
		val routing = app.routingHelper
		if (!routing.isFollowingMode) {
			backOnline.follow(false)
		} else if (!routing.isRouteCalculated || routing.isDeviatedFromRoute || routing.isRouteOld) {
			routing.recalculateRouteDueToSettingsChange(false)
		}
	}

	/** Where the phone has [found] nothing: what the server answers, the way that is there already, or why there is none. */
	private fun beyond(found: RouteCalculationResult, question: WayQuestion?, params: RouteCalculationParams): RouteCalculationResult {
		val key = params.mode.stringKey
		val before = failures[key]
		val failure = if (question == null) null else if (before?.saysAll(params) == true) before.failure else try {
			return ask(question, params, found.missingMapsCalculationResult?.missingMapsRoutingContext).also {
				failures.remove(key)
				app.runInUIThread { backOnline.follow(false) }
			}
		} catch (e: WayException) {
			LOG.info("Way online: ${e.failure}, ${e.message}")
			e.failure
		} catch (e: IOException) {
			// Not its message: that can have an address in it
			LOG.info("Way online: ${e.javaClass.simpleName}")
			if (e.isTooSlow || e.isShutOut(app)) Failure.NO_ANSWER else Failure.NO_CONNECTION
		} catch (e: InterruptedException) {
			return found
		}
		if (failure == Failure.NO_CONNECTION && app.routingHelper.isFollowingMode) {
			app.runInUIThread { backOnline.follow(true) }
		}
		if (isKept(params, failure)) {
			// Without a word of maps: OsmAnd keeps the route that is there then, and tries again
			return RouteCalculationResult(app.getString((failure ?: Failure.NO_WAY).title))
		}
		if (failure != null && params.start != null) {
			failures[key] = Missed(LatLon(params.start.latitude, params.start.longitude), params.intermediates.orEmpty().toList(), params.end, failure)
		}
		return found
	}

	/** [phone]: what that knew when it found no way. */
	private fun ask(question: WayQuestion, params: RouteCalculationParams, phone: RoutingContext?): RouteCalculationResult {
		val progress = params.calculationProgress
		// OsmAnd reads these after it as well, and would put its card with the missing maps on the sheet
		progress.missingMapsCalculationResult = null
		progress.resetFastRoutingStatus()
		val began = SystemClock.elapsedRealtime()
		val route = routeOf(read(answerTo(question, progress), params.leftSide).first(), params)
		answerOf(route)?.phone = phone
		LOG.info("Way online: ${answerOf(route)?.ways?.size} in ${SystemClock.elapsedRealtime() - began} ms")
		return route
	}

	/**
	 * Whether the way that is there is better than none: somebody is on it, or has only planned it and has moved a little since. What becomes of one that the phone has found itself
	 * OsmAnd knows best, as long as nobody else was asked.
	 */
	private fun isKept(params: RouteCalculationParams, failure: Failure?): Boolean {
		val routing = app.routingHelper
		val route = routing.route
		return when {
			failure == null && !hasTold(route) -> false
			// It is asked again as the trip goes on, until there is one: from the next road, if there is none here. With a route that lacks maps OsmAnd would look for no other
			!route.isCalculated -> routing.isFollowingMode && failure != null && failure != Failure.TOO_FAR
			routing.isFollowingMode || routing.isPauseNavigation -> true
			else -> params.onlyStartPointChanged && isNear(route, params.start)
		}
	}

	private fun isNear(route: RouteCalculationResult, start: Location): Boolean = route.immutableAllLocations.asSequence().zipWithNext().any { (from, to) ->
		MapUtils.getOrthogonalDistance(start.latitude, start.longitude, from.latitude, from.longitude, to.latitude, to.longitude) < STILL_NEAR_M
	}

	/** The phone finds no way for the route with that progress, and the server has not been heard yet: until then nobody can say that maps are missing. */
	fun isLooking(progress: RouteCalculationProgress?): Boolean = progress != null && looking === progress

	/** Why the server has no way to that place by that mode, the last time that it was asked. */
	fun failureOf(mode: ApplicationMode, end: LatLon): Failure? = failures[mode.stringKey]?.takeIf { it.end == end }?.failure

	/** Whether the phone could ask for one by that mode. */
	fun canFind(mode: ApplicationMode): Boolean = meansOf(mode) != null

	/** Whether it is told of a wish that the phone's own router has that name for (see [WayQuestion]). It knows nothing of the others, and its way may go against them. */
	fun isToldOf(wish: String, mode: ApplicationMode): Boolean {
		val means = meansOf(mode)
		if (wish == GeneralRouter.USE_SHORTEST_WAY && means != Means.CAR) {
			// The others are not told that together with anything else, or they would forget all but that
			return app.settings.avoidedBy(mode).isEmpty() && !isWished(AVOID_STAIRS, mode) && !isWished(AVOID_BORDERS, mode)
		}
		return wish in TOLD || wish in when (means) {
			Means.CAR -> TOLD_BY_CAR
			Means.BICYCLE -> TOLD_BY_BICYCLE
			Means.FOOT -> TOLD_ON_FOOT
			null -> emptySet()
		}
	}

	/** What a way from there has on it of all that can be avoided, by the same names. Such a wish is a matter of more or less to the server: where there is no other way it takes a ferry all the same. */
	fun passedOn(route: RouteCalculationResult): Set<String> {
		if (!hasTold(route)) {
			return emptySet()
		}
		val roads = route.originalRoute.orEmpty().map { it.getObject() }
		return setOfNotNull(GeneralRouter.AVOID_FERRIES.takeIf { roads.any { it.route == "ferry" } }, GeneralRouter.AVOID_TOLL.takeIf { roads.any { it.getValue("toll") == "yes" } },
			GeneralRouter.AVOID_MOTORWAY.takeIf { roads.any { it.highway == "motorway" } })
	}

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
		val best = firstTold(route)
		return answer.ways.filter { it.firstOrNull() !== best }.take(most).mapNotNull { roads ->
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

	/** A way that begins some metres from where the trip does has a straight piece before it, which is OsmAnd's. */
	private fun firstTold(route: RouteCalculationResult?): RouteSegmentResult? = route?.immutableAllSegments?.take(2)?.firstOrNull { it?.getObject()?.region is ToldRegion }

	private fun answerOf(route: RouteCalculationResult?): ToldRegion? = firstTold(route)?.getObject()?.region as? ToldRegion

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
			avoidsStairs = isWished(AVOID_STAIRS, mode),
			avoidsBorders = isWished(AVOID_BORDERS, mode),
			isShortest = !params.fast,
			pace = when {
				means == Means.CAR -> null
				speed.isSetForMode(mode) -> speed.getModeValue(mode).toDouble()
				else -> Pace.onFlat(means == Means.BICYCLE)
			},
			size = if (means == Means.CAR) sizeOf(mode) else emptyMap(),
			// On the way nobody chooses
			others = if (app.routingHelper.isFollowingMode) 0 else MOST_OTHERS)
	}

	private fun isWished(name: String, mode: ApplicationMode): Boolean = app.settings.getCustomRoutingBooleanProperty(name, false).getModeValue(mode)

	/** As far as it was told to OsmAnd, which has the same names and units for it. */
	private fun sizeOf(mode: ApplicationMode): Map<String, Double> =
		listOf(GeneralRouter.VEHICLE_HEIGHT, GeneralRouter.VEHICLE_WIDTH, GeneralRouter.VEHICLE_LENGTH, GeneralRouter.VEHICLE_WEIGHT)
			.associateWith { app.settings.getCustomRoutingProperty(it, "0.0").getModeValue(mode)?.toDoubleOrNull() ?: 0.0 }.filterValues { it > 0 }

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
	private fun answerTo(question: WayQuestion, progress: RouteCalculationProgress): String {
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
			val isReached = AtomicBoolean()
			val answer = FutureTask { send(connection, question.write(), isReached) }
			Thread(answer, "Way online").start()
			while (true) {
				try {
					return answer.get(LOOK_MS, TimeUnit.MILLISECONDS)
				} catch (e: TimeoutException) {
					// Android takes its own time to look up where the server is, whatever it was told of time. Until then nobody hears which maps would do
					val isOut = !isReached.get() && SystemClock.elapsedRealtime() - askedAt > patience(REACH_MS)
					if (progress.isCancelled || isOut) {
						connection.disconnect()
					}
					stopIf(progress)
					if (isOut) {
						// As a connection that nobody takes in time: whoever waits for one is told once there is one again
						throw SocketTimeoutException("no connect in time")
					}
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
	private fun send(connection: HttpURLConnection, question: String, isReached: AtomicBoolean): String {
		connection.requestMethod = "POST"
		connection.doOutput = true
		connection.connectTimeout = patience(CONNECT_MS)
		connection.readTimeout = patience(READ_MS)
		connection.setRequestProperty("Content-Type", "application/json")
		connection.setRequestProperty("Accept", "application/json")
		connection.setRequestProperty("User-Agent", PLAIN_CLIENT_NAME)
		// Valhalla's makers ask every app to say in this which one it is
		connection.setRequestProperty("X-Client-Id", CLIENT)
		connection.connect()
		isReached.set(true)
		connection.outputStream.use { it.write(question.toByteArray()) }
		// The page on privacy shows what was asked: the address alone says nothing of it here
		app.onlineDoor.sent.add(connection.url, question)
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

		private const val CONNECT_MS = 5000
		private const val REACH_MS = 6000
		private const val READ_MS = 20_000
		private const val LOOK_MS = 50L
		/** At least so long from one question to the next, and to the same once more when the server had too much to do. */
		private const val REST_MS = 1100L
		private const val AGAIN_MS = 2500L
		private const val TRIES = 2
		private const val MOST_OTHERS = 2
		private const val MOVING_M_S = 2.5f
		private const val MAP_STEP_M = 12_000f
		private const val STILL_NEAR_M = 1000.0
		private const val STILL_THERE_M = 100.0
		/** As OsmAnd's router has them. */
		private const val AVOID_STAIRS = "avoid_stairs"
		private const val AVOID_BORDERS = "avoid_borders"

		private val TOLD = setOf(GeneralRouter.AVOID_FERRIES, GeneralRouter.AVOID_UNPAVED, GeneralRouter.USE_SHORTEST_WAY)
		private val TOLD_BY_CAR = setOf(GeneralRouter.AVOID_TOLL, GeneralRouter.AVOID_MOTORWAY, AVOID_BORDERS)
		private val TOLD_BY_BICYCLE = setOf(AVOID_STAIRS, AVOID_BORDERS)
		private val TOLD_ON_FOOT = setOf(AVOID_STAIRS)

		private val BUSY = setOf(429, 502, 503, 504)
		/** Of Valhalla's own numbers. */
		private const val PATH_TOO_LONG = 154
		private val NO_ROAD_THERE = setOf(170, 171, 442)
	}
}
