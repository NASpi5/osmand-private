package net.osmand.plus.mine.engine

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.traffic.Flow
import net.osmand.plus.mine.traffic.RouteTraffic
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.views.layers.RouteActionPoint
import net.osmand.util.MapUtils
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The route, drawn by the new engine with its map and under the map's names. What OsmAnd paints over the map
 * comes to the screen a frame after the map while fingers move it.
 *
 * OsmAnd's route layer tells at each of its drawings which route shows and where on it the phone is
 * (RouteLayer.drawLocations). The route goes to the engine in two parts. What lies far ahead is told once: a
 * long trip has tens of thousands of points. The stretch the phone is on is told anew when the phone has moved
 * on: a few times a second at most, on a trip and off it (OsmAnd tells a new place with every frame of a map
 * that follows the location, also along a route that is only planned or whose trip is paused), and the line
 * begins where the phone was the time before: the location glides on, and the line reaches under it all the
 * way. The arrows at the turns are asked for a few times a
 * second at most as well ([turnsDue]).
 */
internal class EngineRoute(
	private val app: OsmandApplication,
	/** What the cars do on a route; null where nobody knows. */
	private val trafficOn: (RouteCalculationResult) -> RouteTraffic?,
	/** Where a bicycle has a lane or a path on a route, from which of its points to which. The same list until more is known. */
	private val lanesOn: (RouteCalculationResult) -> List<IntRange>,
	private val isDark: () -> Boolean,
	/** A source of the style that is loaded; null while there is none. */
	private val source: (String) -> GeoJsonSource?
) {

	private val handler = Handler(Looper.getMainLooper())
	private var builder: ExecutorService? = null

	private var route: RouteCalculationResult? = null
	private var colour = 0

	/** As it is on the map now: where the cars are held up the route has the colours of that. */
	private var traffic: RouteTraffic? = null

	/** By bicycle they have a colour of their own. */
	private var lanes = emptyList<IntRange>()

	/** The route is one on foot: a row of dots. */
	private var isWalked = false

	/** The point of the route where the near part ends and the far part begins. */
	private var split = 0
	private var farTicket = 0

	// Where the phone was on the route when the near part was last told: the next point of the route, the place
	private var from = -1
	private var latitude = Double.NaN
	private var longitude = Double.NaN
	private var toldAt = 0L

	private var shown = false
	private var asked = false

	/** The arrows at the turns that the engine was last told, as GeoJSON features. */
	private var turns = ""
	private var turnsSaid = false

	/** What they were made of. */
	private var turnsTold: Any? = null

	// What the arrows were last worked out for, and when: [turnsDue]
	private var turnsRoute: RouteCalculationResult? = null
	private var turnsPoint = -1
	private var turnsZoom = -1
	private var turnsAt = 0L

	// A new place on the route that was not told, the last telling being a moment ago: OsmAnd is asked to draw
	// again when the time is up, as it may not do so by itself (a map at rest between two fixes)
	private var owed = false
	private val catchUp = Runnable {
		owed = false
		app.osmandMap.refreshMap()
	}
	private var saidAt = 0L

	/** False if the engine cannot draw the route now: OsmAnd paints it then. */
	fun show(route: RouteCalculationResult, projection: Location?, start: Int, colour: Int): Boolean {
		val near = source(NEAR_SOURCE) ?: return false
		source(FAR_SOURCE) ?: return false
		val locations = route.immutableAllLocations
		val last = locations.size - 1
		if (last < 1) {
			return false
		}
		asked = true
		val opaque = colour or OPAQUE
		val first = start.coerceIn(0, last)
		val placeLatitude = projection?.latitude ?: Double.NaN
		val placeLongitude = projection?.longitude ?: Double.NaN
		val traffic = trafficOn(route)
		val lanes = lanesOn(route)
		val another = route !== this.route || opaque != this.colour || traffic !== this.traffic || lanes !== this.lanes
		val now = SystemClock.uptimeMillis()
		if (!another && shown) {
			if (first == from && same(placeLatitude, latitude) && same(placeLongitude, longitude)) {
				return true
			}
			if (now - toldAt < NEAR_MILLIS) {
				if (!owed) {
					owed = true
					handler.postDelayed(catchUp, NEAR_MILLIS - (now - toldAt))
				}
				return true
			}
		}
		// Where the line begins: at the place of the phone, or where the phone was the time before
		var headFrom = first
		var headLatitude = placeLatitude
		var headLongitude = placeLongitude
		if (!another && from in 0..first && !latitude.isNaN() && !placeLatitude.isNaN()
			&& MapUtils.getDistance(latitude, longitude, placeLatitude, placeLongitude) < BEHIND_METRES) {
			headFrom = from
			headLatitude = latitude
			headLongitude = longitude
		}
		val before = from
		this.route = route
		this.traffic = traffic
		this.lanes = lanes
		this.colour = opaque
		isWalked = isWalked(route)
		from = first
		latitude = placeLatitude
		longitude = placeLongitude
		toldAt = now

		if (another) {
			split = min(headFrom + NEAR_POINTS, last)
			showFar(locations, split, last, opaque, traffic, lanes, 0)
		} else if (split < last && headFrom > split - NEAR_MARGIN) {
			// The near part reaches further at once, and lies over the start of the far part until that is cut
			split = min(headFrom + NEAR_POINTS, last)
			showFar(locations, split, last, opaque, traffic, lanes, FAR_DELAY)
		}
		val made = EngineOverlays.Lines()
		lines(made, locations, min(headFrom, split), split, headLatitude, headLongitude, opaque)
		traffic?.let { jams(made, it, min(headFrom, split), split, headLatitude, headLongitude) }
		addLanes(made, locations, lanes, min(headFrom, split), split, headLatitude, headLongitude)
		val told = made.toString()
		near.setGeoJson(EngineOverlays.collection(told))
		if (!shown) {
			shown = true
			LOG.info("Map engine: draws the route, ${locations.size} points")
		} else if (now - saidAt >= SAY_MILLIS && (told.isEmpty() || abs(first - before) > SAY_POINTS)) {
			// The phone does not leap along a route: this tells of a place on it that is not the phone's
			saidAt = now
			LOG.info("Map engine: the route from point $first of $last now, from $before before"
					+ (if (projection == null) ", no place on it" else "") + (if (told.isEmpty()) ", nothing left" else ""))
		}
		return true
	}

	/** Whether the route has arrows at its turns: on a trip, as in Google Maps, and not on the dots of one on foot. */
	fun hasTurns(route: RouteCalculationResult): Boolean = app.routingHelper.isFollowingMode && !isWalked(route)

	private fun isWalked(route: RouteCalculationResult) = route.appMode?.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) == true

	/**
	 * Whether the arrows at the turns are to be worked out again. OsmAnd walks all that is left of the route
	 * for them, on the main thread, and its layer draws at every frame of a map that moves: on a long trip
	 * that was a walk along tens of thousands of points at every frame. Now at once for another route, another
	 * point of it or another zoom level, and otherwise a few times a second, for the part of the map that
	 * has come to the screen since (the layer asks for the arrows of the screen and of as far again around
	 * it, so the map can move on meanwhile).
	 */
	fun turnsDue(route: RouteCalculationResult, point: Int, zoom: Int): Boolean {
		val now = SystemClock.uptimeMillis()
		if (route === turnsRoute && point == turnsPoint && zoom == turnsZoom && now - turnsAt < TURNS_MILLIS) {
			if (!owed) {
				// The map may come to rest before the time is up: OsmAnd draws once more then
				owed = true
				handler.postDelayed(catchUp, TURNS_MILLIS - (now - turnsAt))
			}
			return false
		}
		turnsRoute = route
		turnsPoint = point
		turnsZoom = zoom
		turnsAt = now
		return true
	}

	/**
	 * The arrows at the turns of the route that OsmAnd would paint now, each a line along the route through a
	 * turn; null for none, but for the one turn that somebody looks at before setting off ([EngineOverlays.step]).
	 * The engine draws them in white on the route's line, with a head where each ends. A route on foot is a row of
	 * dots: there they have an edge in its colour.
	 */
	fun showTurns(arrows: List<List<RouteActionPoint>>?) {
		val wanted = arrows ?: EngineOverlays.step
		if (wanted === turnsTold) {
			return
		}
		val edge = if (isWalked) colour else Color.WHITE
		val head = if (isWalked) EngineImages.TURN_HEAD + "/" + EngineOverlays.hex(colour) else EngineImages.TURN_HEAD
		val made = EngineOverlays.Lines()
		val heads = StringBuilder()
		var count = 0
		if (wanted != null) {
			for (arrow in wanted) {
				val last = arrow.size - 1
				if (last < 1) {
					continue
				}
				count++
				made.begin(TURN, Color.WHITE, edge)
				for (point in arrow) {
					made.point(point.location.latitude, point.location.longitude)
				}
				made.end()
				// The head points the way the arrow's last stretch goes that is long enough to tell
				val end = arrow[last].location
				var before = last - 1
				while (before > 0 && arrow[before].location.distanceTo(end) < HEAD_METRES) {
					before--
				}
				heads.append(",{\"type\":\"Feature\",\"properties\":{\"kind\":\"").append(TURN_HEAD)
					.append("\",\"image\":\"").append(head)
					.append("\",\"turn\":").append(Math.round(arrow[before].location.bearingTo(end)))
					.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
					.append(end.longitude).append(',').append(end.latitude).append("]}}")
			}
		}
		val lines = made.toString()
		val now = if (lines.isEmpty()) "" else lines + heads
		if (now == turns) {
			turnsTold = wanted
			return
		}
		val source = source(TURNS_SOURCE) ?: return
		source.setGeoJson(EngineOverlays.collection(now))
		turns = now
		turnsTold = wanted
		if (!turnsSaid && count > 0) {
			turnsSaid = true
			LOG.info("Map engine: draws the arrows at the route's turns, $count in view")
		}
	}

	/** OsmAnd's layers have all drawn: a route that none of them asked for is gone. */
	fun drawn() {
		if (!asked) {
			if (!isRenewed()) {
				hide()
			} else if (!owed) {
				// Looked at again in a while, should OsmAnd give the route up without drawing the map anew
				owed = true
				handler.postDelayed(catchUp, RENEW_MILLIS)
			}
		}
		asked = false
	}

	/**
	 * OsmAnd has let go of the route to work it out again, to the place it led to: at the start of a trip, or
	 * for another way of travelling. The line stays until the new one comes, and does not flicker.
	 */
	private fun isRenewed(): Boolean {
		val end = route?.immutableAllLocations?.lastOrNull() ?: return false
		val helper = app.routingHelper
		val goal = helper.finalLocation ?: return false
		return helper.isRouteBeingCalculated && MapUtils.getDistance(goal, end.latitude, end.longitude) < SAME_GOAL_METRES
	}

	private fun hide() {
		if (shown) {
			LOG.info("Map engine: no route to draw any more")
			forget()
			source(NEAR_SOURCE)?.setGeoJson(NOTHING)
			source(FAR_SOURCE)?.setGeoJson(NOTHING)
			source(TURNS_SOURCE)?.setGeoJson(NOTHING)
		}
	}

	/** The style is gone, and what its sources had: the route is told again when OsmAnd next draws. */
	fun forget() {
		handler.removeCallbacks(catchUp)
		owed = false
		shown = false
		turns = ""
		turnsSaid = false
		turnsTold = null
		turnsRoute = null
		route = null
		traffic = null
		lanes = emptyList()
		from = -1
		latitude = Double.NaN
		longitude = Double.NaN
		farTicket++
	}

	fun close() {
		forget()
		builder?.shutdown()
		builder = null
	}

	/** The far part, from [split] to the end. A long one is put into words on a thread of its own. */
	private fun showFar(locations: List<Location>, split: Int, last: Int, colour: Int, traffic: RouteTraffic?, lanes: List<IntRange>, delay: Long) {
		val ticket = ++farTicket
		val build = Runnable {
			val made = EngineOverlays.Lines()
			lines(made, locations, split, last, Double.NaN, Double.NaN, colour)
			traffic?.let { jams(made, it, split, last, Double.NaN, Double.NaN) }
			addLanes(made, locations, lanes, split, last, Double.NaN, Double.NaN)
			val data = EngineOverlays.collection(made.toString())
			handler.postDelayed({
				if (ticket == farTicket) {
					source(FAR_SOURCE)?.setGeoJson(data)
				}
			}, delay)
		}
		if (last - split > ASYNC_POINTS) {
			val worker = builder ?: Executors.newSingleThreadExecutor { task ->
				Thread(task, "Engine route").apply { priority = Thread.NORM_PRIORITY - 1 }
			}.also { builder = it }
			worker.execute(build)
		} else {
			build.run()
		}
	}

	/**
	 * The route's points from [begin] to [end] as lines, after the place at [headLatitude], [headLongitude] if
	 * there is one. Dotted where the route is not on a road: from where the trip starts to the road, and from
	 * the road to where it ends. On foot it is dots all the way, told from their far end: there they begin, and
	 * those ahead of the phone stay where they are when it moves on.
	 */
	private fun lines(made: EngineOverlays.Lines, locations: List<Location>, begin: Int, end: Int,
		headLatitude: Double, headLongitude: Double, colour: Int) {
		val edge = ColorUtils.blendARGB(colour, Color.BLACK, EDGE_DARKEN) or OPAQUE
		if (isWalked) {
			made.begin(ON_FOOT, colour, edge)
			for (i in end downTo begin) {
				made.point(locations[i].latitude, locations[i].longitude)
			}
			if (!headLatitude.isNaN() && !headLongitude.isNaN()) {
				made.point(headLatitude, headLongitude)
			}
			made.end()
			return
		}
		var open: String? = null
		if (!headLatitude.isNaN() && !headLongitude.isNaN()) {
			open = ON_ROAD
			made.begin(ON_ROAD, colour, edge)
			made.point(headLatitude, headLongitude)
		} else if (begin >= end) {
			return
		}
		for (i in begin..end) {
			val at = locations[i]
			if (i < end) {
				val kind = if (isEnd(at) || isEnd(locations[i + 1])) OFF_ROAD else ON_ROAD
				if (kind != open) {
					if (open != null) {
						made.point(at.latitude, at.longitude)
						made.end()
					}
					made.begin(kind, colour, edge)
					open = kind
				}
			}
			made.point(at.latitude, at.longitude)
		}
		made.end()
	}

	/** Where the cars are held up from the route's point [begin] to [end], as lines over its own: from the place of the phone on, as that one. */
	private fun jams(made: EngineOverlays.Lines, traffic: RouteTraffic, begin: Int, end: Int, headLatitude: Double, headLongitude: Double) {
		val way = traffic.way
		if (end >= way.points.size) {
			return
		}
		val next = way.points[begin]
		val ahead = if (headLatitude.isNaN() || headLongitude.isNaN()) 0.0 else MapUtils.getDistance(headLatitude, headLongitude, next.latitude, next.longitude)
		made.jams(traffic, way.metres[begin] - ahead, way.metres[end]) {
			val colour = colourOf(it)
			made.begin(ON_ROAD, colour, ColorUtils.blendARGB(colour, Color.BLACK, EDGE_DARKEN) or OPAQUE)
		}
	}

	/** Where a bicycle has a lane or a path from the route's point [begin] to [end], as lines over its own: from the place of the phone on, as that one. */
	private fun addLanes(made: EngineOverlays.Lines, locations: List<Location>, lanes: List<IntRange>, begin: Int, end: Int, headLatitude: Double, headLongitude: Double) {
		if (lanes.isEmpty()) {
			return
		}
		val colour = if (isDark()) LANES_DARK else LANES
		val edge = ColorUtils.blendARGB(colour, Color.BLACK, EDGE_DARKEN) or OPAQUE
		for (lane in lanes) {
			val first = max(lane.first, begin)
			val last = min(lane.last, end)
			// The phone is on it, or there is more than its end ahead
			val isHead = begin > lane.first && begin <= lane.last && !headLatitude.isNaN() && !headLongitude.isNaN()
			if (last < first || last == first && !isHead) {
				continue
			}
			made.begin(ON_ROAD, colour, edge)
			if (isHead) {
				made.point(headLatitude, headLongitude)
			}
			for (i in first..last) {
				made.point(locations[i].latitude, locations[i].longitude)
			}
			made.end()
		}
	}

	private fun isEnd(location: Location) = RouteCalculationResult.FIRST_LAST_LOCATION_PROVIDER == location.provider

	/** Also when both are not a number. */
	private fun same(a: Double, b: Double) = a == b || a.isNaN() && b.isNaN()

	/** As the traffic beside the roads has them. */
	private fun colourOf(flow: Flow): Int = when (flow) {
		Flow.SLOW -> SLOW
		Flow.HEAVY -> HEAVY
		Flow.STANDING, Flow.CLOSED -> STANDING
	}

	private companion object {
		val LOG = PlatformUtil.getLog(EngineRoute::class.java)

		const val SLOW = 0xFFF39C1F.toInt()
		const val HEAVY = 0xFFE23B30.toInt()
		const val STANDING = 0xFF8F1D17.toInt()

		/** As the bar of the way's roads has the cycle lanes (mine_ride_lanes_light and _dark). */
		const val LANES = 0xFF188038.toInt()
		const val LANES_DARK = 0xFF1F8F45.toInt()

		/** The sources of the style, as mine-style/make_style.py names them, and the kinds of line in them. */
		const val FAR_SOURCE = "mapsand-route"
		const val NEAR_SOURCE = "mapsand-route-near"
		const val TURNS_SOURCE = "mapsand-turns"
		const val ON_ROAD = "route"
		const val OFF_ROAD = "walk"
		const val ON_FOOT = "foot"
		const val TURN = "turn"
		const val TURN_HEAD = "head"

		/** A last stretch of an arrow shorter than this does not tell which way its head points. */
		const val HEAD_METRES = 2f

		const val NOTHING = "{\"type\":\"FeatureCollection\",\"features\":[]}"
		const val OPAQUE = 0xFF000000.toInt()
		const val EDGE_DARKEN = 0.25f

		/** So many points of the route ahead of the phone are in the near part, which is told often. */
		const val NEAR_POINTS = 400

		/** The near part is made longer when fewer points than this are left of it. */
		const val NEAR_MARGIN = 60

		/** The far part is cut this long after the near part was made longer, when the engine has drawn that. */
		const val FAR_DELAY = 700L

		/** A far part with more points is put into words off the main thread. */
		const val ASYNC_POINTS = 2000

		/** Further than this from the last place, the phone has not travelled there along the route. */
		const val BEHIND_METRES = 150.0

		/** The near part is told no more often than this. */
		const val NEAR_MILLIS = 300L

		/** The arrows at the turns are worked out no more often than this for a route, a place on it and a zoom. */
		const val TURNS_MILLIS = 250L

		/** A route that ends this near to where OsmAnd is heading leads to the same place. */
		const val SAME_GOAL_METRES = 300.0
		const val RENEW_MILLIS = 1000L

		/** The log tells of a leap along the route of more points than this, and no more often than this. */
		const val SAY_POINTS = 3
		const val SAY_MILLIS = 1000L
	}
}
