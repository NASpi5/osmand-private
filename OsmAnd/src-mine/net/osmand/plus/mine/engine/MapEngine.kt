package net.osmand.plus.mine.engine

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateOf
import androidx.core.graphics.ColorUtils
import gnu.trove.list.array.TIntArrayList
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.QuadRect
import net.osmand.data.RotatedTileBox
import net.osmand.osm.edit.Node
import net.osmand.osm.edit.Way
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mine.place.PinShape
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.views.MapViewWithLayers
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.layers.RouteActionPoint
import kotlin.math.hypot

/**
 * The new map engine: MapLibre draws the map on the graphics chip from vector tiles (OpenFreeMap's, which
 * need no key and no Google), and moves it under the fingers itself. OsmAnd keeps everything else: search,
 * routes, navigation, its screens, and what its layers draw over the map.
 *
 * The engine's map lies in a view of its own under OsmAnd's layers ([EngineHost]). OsmAnd's picture of where
 * the map is and the engine's camera are kept the same in both directions. OsmAnd's own renderer stays in
 * the app: with the engine off, or after a start that it did not get through, the map is drawn as before.
 *
 * On the main thread, but for [isOn], [transitToRead] and [readTransit].
 */
object MapEngine {

	private val LOG = PlatformUtil.getLog(MapEngine::class.java)

	private const val PREFERENCES = "mapsand_engine"
	// Not "on": under that name a phone has kept its switch from the time when the engine was off until the
	// switch was turned, and the engine would stay off where it was tried then and turned off again
	private const val KEY_ON = "draws"
	private const val KEY_STARTING = "starting"
	private const val KEY_SINCE = "starting_since"
	private const val KEY_FAILED = "failed"
	private const val KEY_SATELLITE = "satellite"
	private const val KEY_FETCHES = "fetches"

	/** On from the first start. Its switch in the layers sheet goes back to OsmAnd's own renderer. */
	private const val ON_AT_FIRST = true

	/** The edge of the line chosen at a stop: its colour, this much darker. As a journey's lines have it. */
	private const val STOP_LINE_EDGE = 0.25f
	private const val OPAQUE = -0x1000000

	private const val UNKNOWN = 0
	private const val OFF = 1
	private const val ON = 2

	@Volatile
	private var state = UNKNOWN

	/** The engine is off because the app did not live through its last start: what is to be said of it, once. Else 0. */
	@StringRes
	private var failure = 0

	/**
	 * The engine has drawn its map for some seconds in this run of the app. A map screen that is made anew
	 * later in the same run (the phone was turned, the language changed) does not put its start in doubt
	 * again: OsmAnd ends the app itself to start it afresh after such changes, which is no failure.
	 */
	@Volatile
	private var proven = false

	/** One for each map screen that has the engine's map, until its activity is gone. */
	private val hosts = HashMap<MapViewWithLayers, EngineHost>()

	/** The engine of the map on the screen, the one OsmAnd's map view talks to. */
	internal var current: EngineHost? = null
		private set

	/** What moves the map for OsmAnd while an engine draws it: OsmAnd's map view has it in place of its own. */
	internal var moves: EngineMoves? = null
		private set

	/** Whether the engine draws the map, in place of OsmAnd's renderer. Asked often, from any thread. */
	@JvmStatic
	fun isOn(context: Context): Boolean {
		val known = state
		return (if (known == UNKNOWN) read(context) else known) == ON
	}

	@Synchronized
	private fun read(context: Context): Int {
		if (state == UNKNOWN) {
			val preferences = preferences(context)
			var on = preferences.getBoolean(KEY_ON, ON_AT_FIRST)
			if (on && preferences.getBoolean(KEY_STARTING, false)) {
				on = isForgiven(context, preferences)
			}
			state = if (on) ON else OFF
		}
		return state
	}

	/**
	 * The app died while the engine started. If that came from outside, the engine has nothing to do with it. Else OsmAnd's renderer draws the map
	 * in this run, and the engine is tried again in the next: only a second time in a row turns it off.
	 */
	private fun isForgiven(context: Context, preferences: SharedPreferences): Boolean {
		val edit = preferences.edit().remove(KEY_STARTING)
		val isForgiven = LastEnd(context).isFromOutside(preferences.getLong(KEY_SINCE, 0))
		if (isForgiven) {
			LOG.info("Map engine: the app was ended from outside in its last start")
		} else if (preferences.getBoolean(KEY_FAILED, false)) {
			edit.putBoolean(KEY_ON, false).remove(KEY_FAILED)
			failure = R.string.mine_engine_failed
			LOG.warn("Map engine: off, the app did not get through its last two starts")
		} else {
			edit.putBoolean(KEY_FAILED, true)
			failure = R.string.mine_engine_failed_once
			LOG.warn("Map engine: off for this run, the app did not get through its last start")
		}
		edit.commit()
		return isForgiven
	}

	/**
	 * Puts the engine's map into [container] if the engine is on, or takes it out if it is off. True when the
	 * engine draws the map there: OsmAnd's own renderers are left out then. Called whenever OsmAnd sets up
	 * what draws its map.
	 */
	@JvmStatic
	fun attach(container: MapViewWithLayers, tileView: OsmandMapTileView, androidAuto: Boolean): Boolean {
		val app = tileView.application
		val existing = hosts[container]
		if (androidAuto || !isOn(app)) {
			if (existing != null) {
				hosts.remove(container)
				existing.destroy()
			}
			if (failure != 0) {
				app.showToastMessage(failure)
				failure = 0
			}
			return false
		}
		if (existing != null && existing.isAlive) {
			take(existing, tileView)
			return true
		}
		hosts.remove(container)
		// Kept until the map has been on the screen for a while: a start that kills the app is not tried again and again
		starting(app)
		val host = try {
			EngineHost.create(container, tileView)
		} catch (e: Throwable) {
			LOG.error("Map engine: did not start", e)
			write(app, false)
			app.showToastMessage(R.string.mine_engine_failed)
			return false
		}
		hosts[container] = host
		take(host, tileView)
		if (!host.isStarted) {
			// Made while its screen is off: it draws nothing yet, and says so itself when it does
			started(app, false)
		}
		return true
	}

	/** The last map to be set up is the one on the screen. */
	private fun take(host: EngineHost, tileView: OsmandMapTileView) {
		current = host
		EngineOverlays.listener = host
		tileView.setForeignEngine(host)
		// OsmAnd's own movements of the map are the engine's too, a step for each frame of the screen
		val moves = movesOf(tileView)
		moves.replaced.stopAnimating()
		moves.attach({ current?.onMapRefresh() }, { current?.tripCosts().orEmpty() })
		tileView.setAnimatedDraggingThread(moves)
		host.onTaken()
	}

	private fun movesOf(tileView: OsmandMapTileView): EngineMoves {
		val known = moves
		if (known != null && known.isFor(tileView)) {
			return known
		}
		known?.close()
		val own = tileView.animatedDraggingThread
		val made = EngineMoves(tileView, if (own is EngineMoves) own.replaced else own)
		moves = made
		return made
	}

	/** [host] is gone: OsmAnd's map view lets go of it, unless another has taken its place. */
	internal fun released(host: EngineHost, container: MapViewWithLayers, tileView: OsmandMapTileView) {
		if (hosts[container] === host) {
			hosts.remove(container)
		}
		if (current === host) {
			current = null
			EngineOverlays.listener = null
			tileView.setForeignEngine(null)
			// OsmAnd's own thread moves the map again
			moves?.let {
				it.detach()
				if (tileView.animatedDraggingThread === it) {
					tileView.setAnimatedDraggingThread(it.replaced)
				}
			}
		}
	}

	/**
	 * A map of the engine's is about to be made, or to draw: until [started], a death of the app is taken for
	 * the engine's doing. True if that is so, false once the engine has shown in this run that it works.
	 */
	internal fun starting(context: Context): Boolean {
		if (proven) {
			return false
		}
		preferences(context).edit().putBoolean(KEY_STARTING, true).putLong(KEY_SINCE, System.currentTimeMillis()).commit()
		return true
	}

	/**
	 * The engine's map has been on the screen for a while ([well]), or is off it again in good order: a death
	 * of the app is not the engine's doing any more.
	 */
	internal fun started(context: Context, well: Boolean) {
		if (well) {
			proven = true
		}
		val preferences = preferences(context)
		if (preferences.getBoolean(KEY_STARTING, false)) {
			val edit = preferences.edit().remove(KEY_STARTING)
			if (well) {
				edit.remove(KEY_FAILED)
			}
			edit.apply()
			LOG.info("Map engine: " + if (well) "started well" else "off the screen in good order")
		}
	}

	/** The switch in the layers sheet. The map changes hands at once. */
	fun setOn(activity: MapActivity, on: Boolean) {
		val app = activity.getApp()
		if (isOn(app) == on) {
			return
		}
		write(app, on)
		LOG.info("Map engine: turned " + if (on) "on" else "off")
		// As OsmAnd does when its own renderer is changed in its settings
		app.osmandMap.setupRenderingView()
		activity.refreshMapComplete()
		app.downloadThread.runReloadIndexFilesSilent()
	}

	private fun write(context: Context, on: Boolean) {
		synchronized(this) {
			state = if (on) ON else OFF
		}
		preferences(context).edit().putBoolean(KEY_ON, on).remove(KEY_STARTING).apply()
	}

	/** A tap on the line that names where the engine's map comes from: it tells the rest. True if it was. */
	internal fun tapOnAttribution(point: PointF): Boolean = current?.tapOnAttribution(point.x, point.y) ?: false

	/** The place of the map's own that shows at a spot on the screen, if the engine draws the map. */
	internal fun placeAt(point: PointF): TappedPlace? = current?.placeAt(point)

	/**
	 * OsmAnd's location layer tells what it would paint over the map now, and the engine draws that with its
	 * map ([EnginePuck]). False if it does not: the layer paints it then.
	 */
	@JvmStatic
	fun showLocation(latitude: Double, longitude: Double, atCentre: Boolean, pixelsPerMetre: Double, animate: Boolean,
		accuracy: Float, heading: Float?, headingWithMap: Boolean, compass: Int, bearing: Float?, withMap: Boolean,
		rest: Drawable?, moving: Drawable?, beam: Bitmap?, colour: Int, scale: Float): Boolean =
		current?.showLocation(latitude, longitude, atCentre, pixelsPerMetre, animate, accuracy, heading, headingWithMap,
			compass, bearing, withMap, rest, moving, beam, colour, scale) ?: false

	/**
	 * OsmAnd's route layer tells which route it would paint over the map now, from [start] among its points
	 * and from the place of the phone on it, and the engine draws that with its map ([EngineRoute]). False if
	 * it does not: the layer paints it then.
	 */
	@JvmStatic
	fun showRoute(route: RouteCalculationResult, projection: Location?, start: Int, colour: Int): Boolean =
		current?.showRoute(route, projection, start, colour) ?: false

	/**
	 * OsmAnd's route layer tells which arrows it would paint at the turns of the route that the engine draws,
	 * each a line along the route through a turn; null for none. The engine draws them on the route's line.
	 */
	@JvmStatic
	fun showTurns(arrows: List<List<RouteActionPoint>>?) {
		current?.showTurns(arrows)
	}

	/** Whether the engine shows such arrows on this route now: [EngineRoute.hasTurns]. */
	@JvmStatic
	fun hasTurns(route: RouteCalculationResult): Boolean = current?.hasTurns(route) ?: false

	/**
	 * Whether OsmAnd's route layer is to work out the arrows at the turns again and hand them over
	 * ([showTurns]): [EngineRoute.turnsDue]. It asks at each of its drawings.
	 */
	@JvmStatic
	fun turnsDue(route: RouteCalculationResult, current: Int, zoom: Int): Boolean =
		this.current?.turnsDue(route, current, zoom) ?: false

	/** Two fingers have leant the engine's map back: OsmAnd's compass shows then, as for a map that is turned. */
	@JvmStatic
	fun leansByHand(): Boolean = current?.leansByHand ?: false

	/** A tap on the compass sets such a map level, as in Google Maps. False if the map did not lean. */
	@JvmStatic
	fun setLevel(): Boolean = current?.setLevel() ?: false

	/**
	 * Leans the engine's map back as two fingers would, for a map that turns with the phone. False, and
	 * nothing done, on OsmAnd's own map, on a trip and where the map leans as far already.
	 */
	fun leanBack(): Boolean = current?.leanBack() ?: false

	/** Called when two fingers begin to turn the engine's map. On the main thread. */
	var onTurnedByHand: (() -> Unit)? = null

	/**
	 * A tap on a map of the engine's that leans back, moved to the spot of OsmAnd's flat picture of the map
	 * that shows the place under the finger: OsmAnd's layers tell by that picture what was tapped. To be
	 * recycled by who asked. Null on a level map and on OsmAnd's own, where the tap is right as it is.
	 */
	@JvmStatic
	fun onFlatMap(event: MotionEvent): MotionEvent? {
		val flat = current?.toFlat(event.x, event.y) ?: return null
		return MotionEvent.obtain(event).apply { setLocation(flat.x, flat.y) }
	}

	/**
	 * Whether the engine's map is under way by itself: it glides on after a finger, or OsmAnd flies it to a
	 * place. Not while it goes after the location. A finger that comes down on such a map stops it, and is no
	 * tap on what happens to be under it when it lifts.
	 */
	@JvmStatic
	fun movesByItself(): Boolean = current?.movesByItself() == true || moves?.isPassing == true

	/** A spot of the screen moved as [onFlatMap] moves a tap. Null on a level map and on OsmAnd's own. */
	@JvmStatic
	fun onFlatMap(x: Float, y: Float): PointF? = current?.toFlat(x, y)

	/**
	 * The other way: where the screen shows what OsmAnd's flat picture of the map has at a spot, on a map of
	 * the engine's that leans back. Null on a level map and on OsmAnd's own, where the spot is the same.
	 */
	fun onScreen(x: Float, y: Float): PointF? = current?.onScreen(x, y)

	/**
	 * For telling a tap on what the engine draws upright on the screen (a pin) while its map leans back: the
	 * tap and the foot of the pin, both as OsmAnd's flat picture of the map has them, taken to the screen,
	 * where the pin is as large as it is drawn. As tap x, tap y, foot x, foot y. Null on a level map and on
	 * OsmAnd's own: there the spots are right as they come.
	 */
	@JvmStatic
	fun upright(tapX: Float, tapY: Float, footX: Float, footY: Float): FloatArray? {
		val host = current ?: return null
		val foot = host.onScreen(footX, footY) ?: return null
		val tap = host.onScreen(tapX, tapY) ?: return null
		LOG.debug("Map engine: a touch at ${tap.x.toInt()}, ${tap.y.toInt()} of the screen, the foot of a pin at "
				+ "${foot.x.toInt()}, ${foot.y.toInt()}")
		return floatArrayOf(tap.x, tap.y, foot.x, foot.y)
	}

	/**
	 * Whether a finger is on the head of the sign that this engine has at a place: the sign stands on its foot there, and OsmAnd's layers
	 * look only around the foot. [reach]: how far from the middle of the head it may be, in pixels. Never on OsmAnd's own map.
	 */
	@JvmStatic
	fun isOnHead(latitude: Double, longitude: Double, tapped: PointF, box: RotatedTileBox, reach: Float): Boolean =
		farFromSign(latitude, longitude, tapped, box, PinShape.SIGN.height)?.let { it <= reach } == true

	/**
	 * How far a finger is, in pixels, from the middle of the sign that this engine has at a place, which is [height] dp over that. Null on
	 * OsmAnd's own map.
	 */
	fun farFromSign(latitude: Double, longitude: Double, tapped: PointF, box: RotatedTileBox, height: Float): Float? {
		val host = current ?: return null
		val x = box.getPixXFromLatLon(latitude, longitude)
		val y = box.getPixYFromLatLon(latitude, longitude)
		val foot = host.onScreen(x, y) ?: PointF(x, y)
		val tap = host.onScreen(tapped.x, tapped.y) ?: tapped
		return hypot(tap.x - foot.x, tap.y - foot.y + height * box.density)
	}

	/**
	 * OsmAnd's layer of the open place's pin tells where it would paint the pin now, [width] by [height]
	 * pixels, and the engine draws it with its map ([EngineMarks]). False if it does not: the layer paints it.
	 */
	@JvmStatic
	fun showPin(latitude: Double, longitude: Double, width: Int, height: Int): Boolean =
		current?.showPin(latitude, longitude, width, height) ?: false

	/** What stands beside that pin, from OsmAnd's next drawing on. Null: nothing. */
	fun namePin(name: String?) {
		EngineOverlays.openName = name
	}

	/**
	 * OsmAnd's layer of a route's ends tells what it would paint now: where the route starts, if not where the
	 * phone is, the stops on it and where it ends. The engine draws them with its map ([EngineMarks]). False
	 * if it does not: the layer paints its flags.
	 */
	@JvmStatic
	fun showRouteEnds(start: TargetPoint?, stops: List<TargetPoint>, end: TargetPoint?, scale: Float): Boolean =
		current?.showRouteEnds(start, stops, end, scale) ?: false

	/**
	 * The engine draws the lines of public transport, each in its colour ([EngineTransit]), and OsmAnd's layer
	 * of stops reads them for it. This is the part of the map that the layer is to read now, as a map to ask
	 * its reader for: see [EngineTransit.toRead]. Null if the lines of all that [shown] shows are there, or if
	 * no public transport is chosen to show. Asked at every frame.
	 */
	@JvmStatic
	fun transitToRead(shown: RotatedTileBox): RotatedTileBox? =
		if (current?.showsTransit == true) EngineTransit.toRead(shown) else null

	/** Reads and draws the lines of that part: see [EngineTransit.readPart]. From the layer's reader thread. */
	@JvmStatic
	fun readTransit(app: OsmandApplication, part: QuadRect) = EngineTransit.readPart(app, part)

	/**
	 * Whether OsmAnd's layer of favourites has to hand the saved places over again ([showSaved]). It asks each
	 * time it is to draw: [EngineOverlays.savedChanged].
	 */
	@JvmStatic
	fun savedChanged(show: Boolean, stamp: Long, moving: Any?, anyway: Boolean): Boolean =
		EngineOverlays.savedChanged(show, stamp, moving, anyway)

	/**
	 * The saved places that are to show. The engine draws them with its map, each with OsmAnd's sign for it:
	 * they stay on their places while fingers move the map, where OsmAnd's layer painted them a frame late.
	 */
	@JvmStatic
	fun showSaved(places: EngineOverlays.Saved) = EngineOverlays.setSaved(places)

	/**
	 * Whether OsmAnd's layer of map markers has to hand them over again ([showMarkers]). It asks each time it is
	 * to draw: [EngineOverlays.markersChanged].
	 */
	@JvmStatic
	fun markersChanged(state: Int): Boolean = EngineOverlays.markersChanged(state)

	/** The map markers that are to show: the engine draws their flags with its map. */
	@JvmStatic
	fun showMarkers(markers: EngineOverlays.Markers) = EngineOverlays.setMarkers(markers)

	/** What OsmAnd's layer of tracks tells which of them show, at each of its drawings: the engine draws them. */
	@JvmStatic
	val tracks = EngineTracks()

	/** The places along those tracks, whenever they have changed. */
	@JvmStatic
	fun showTrackPoints(places: EngineOverlays.Saved) = EngineOverlays.setTrackPoints(places)

	/**
	 * OsmAnd's layer of the open place tells at each of its drawings which place it is and the corners of its
	 * outline, and the engine draws that with its map: [EngineOverlays.setOutline].
	 */
	@JvmStatic
	fun showOutline(place: Any?, x: TIntArrayList?, y: TIntArrayList?) = EngineOverlays.setOutline(place, x, y)

	/** OsmAnd's layer of the kinds of places chosen to show, whenever what it shows has changed. */
	@JvmStatic
	fun showPlaces(places: EngineOverlays.Places) = EngineOverlays.setPois(places)

	/**
	 * OsmAnd's layer of public transport stops hands over the stops that show (from close up, or those of a
	 * line that was chosen at a stop): the engine draws them with its map, each a dot.
	 */
	@JvmStatic
	fun showStops(stops: EngineOverlays.Stops) = EngineOverlays.setStops(stops)

	/**
	 * The line that was chosen at a stop of public transport, as OsmAnd's layer of stops has it: its [ways] in
	 * its [colour], null for none. The engine draws it with its map, as it draws a journey's lines.
	 */
	@JvmStatic
	fun showStopLine(ways: List<Way?>?, colour: Int) {
		val made = EngineOverlays.Lines()
		val edge = ColorUtils.blendARGB(colour, Color.BLACK, STOP_LINE_EDGE) or OPAQUE
		for (way in ways.orEmpty()) {
			val nodes: List<Node?> = way?.nodes ?: continue
			made.begin("ride", colour, edge)
			for (node in nodes) {
				if (node != null) {
					made.point(node.latitude, node.longitude)
				}
			}
			made.end()
		}
		EngineOverlays.setLines(EngineOverlays.STOP_LINE, made.toString())
	}

	// Whether the map lies over pictures from above. Null: not read yet
	@Volatile
	private var satellite: Boolean? = null

	/** The engine's map lies over pictures from above (Esri's World Imagery), which need a connection. */
	fun isSatellite(context: Context): Boolean =
		satellite ?: preferences(context).getBoolean(KEY_SATELLITE, false).also { satellite = it }

	/** The engine sees the change at its next frame. */
	fun setSatellite(context: Context, on: Boolean) {
		satellite = on
		preferences(context).edit().putBoolean(KEY_SATELLITE, on).apply()
		current?.refresh()
	}

	// Whether the map asks for the parts of it that the phone does not have. Null: not read yet
	@Volatile
	private var fetches: Boolean? = null

	/** Its server is asked for the parts of the map that the phone does not have. Off, there are only those kept from before and the areas saved. */
	fun isFetching(context: Context): Boolean =
		fetches ?: preferences(context).getBoolean(KEY_FETCHES, true).also { fetches = it }

	/** What waits for that is asked for within a second: see [EngineFetch]. */
	fun setFetching(context: Context, on: Boolean) {
		fetches = on
		preferences(context).edit().putBoolean(KEY_FETCHES, on).apply()
		current?.refresh()
	}

	/** A setting of what the map shows (public transport, cycleways) has changed. */
	fun detailsChanged() {
		current?.onDetails()
	}

	/** Live traffic was switched on or off, or its key has changed: see [Traffic]. */
	fun trafficChanged() {
		current?.onTraffic()
	}

	/**
	 * How the last movement of the engine's map by hand went, for the layers sheet: the frames a second while
	 * the map moved, the frames a second of the screen, and the longest a move waited for its frame, in ms.
	 * Null until a map has been moved.
	 */
	@Volatile
	internal var lastMove: IntArray? = null

	/** Whether a map has been moved by hand, so that there is something to tell in full: [report]. */
	val hasReport get() = EngineReport.hasMoves

	/**
	 * How the engine's map moves on this phone, as text for whoever tunes it: the phone, its graphics chip, its
	 * screen, and the last movements by hand in numbers. Nothing of where the map was. For [done], on the main
	 * thread, a moment later; not at all where no engine has a map on the screen.
	 */
	fun report(done: (String) -> Unit) {
		current?.report(done)
	}

	/**
	 * The next trip that starts soon is driven along its route by itself, for a look at how the map follows a
	 * trip without leaving the room: [EngineTrial]. Good for one trip.
	 */
	var trial: Boolean
		get() = EngineTrial.armed
		set(on) {
			EngineTrial.armed = on
		}

	/** A trip is followed, its panels are on the screen: called some times a second, on the main thread. */
	fun onTrip(app: OsmandApplication) = EngineTrial.onTrip(app)

	/**
	 * Called when a movement of the engine's map by hand has come to rest, whatever it was. OsmAnd's listeners
	 * of the map's place hear of a drag, and of a pinch on a map that does not follow the location: not of a
	 * pinch on a map that follows it (it would stop following), a double tap, a tap with two fingers or two
	 * fingers that lean the map. The search on the map offers the new area by this.
	 */
	var onMovedByHand: (() -> Unit)? = null

	/**
	 * A part of the map on the screen cannot be drawn: the phone has no connection, and that part was neither
	 * looked at before nor saved. The map screen says so under its search bar (MapTopBar), where it reads this.
	 */
	val missing = mutableStateOf(false)

	private fun preferences(context: Context): SharedPreferences =
		(context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
