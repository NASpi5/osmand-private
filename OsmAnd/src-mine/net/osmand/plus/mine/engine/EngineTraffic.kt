package net.osmand.plus.mine.engine

import android.os.Handler
import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.android.style.sources.Source as StyleSource

/**
 * Live traffic on the engine's map: beside the middle of a road, for each way the cars go, a line that is green
 * where they go as fast as they can and red where they stand, and a broken line where a road is closed. The
 * lines lie over the roads and under all else. They come from [Traffic].
 *
 * MapLibre asks for a tile once and keeps what came for as long as the tile is on the screen. Traffic is old
 * after some minutes, so the lines are fetched anew, as a set of their own beside the old ones, and take their
 * place once they are there: the map is at no time without. What was fetched is not kept on the disk.
 *
 * All of it on the main thread. [isMoving] tells whether a hand moves the map: fresh lines wait for its end.
 */
internal class EngineTraffic(private val app: OsmandApplication, private val handler: Handler, private val isMoving: () -> Boolean) {

	/** The lines of one [Traffic.Turn] on the map. */
	private class Lines(val turn: Traffic.Turn, val source: String, val layers: List<String>, val since: Long)

	private var style: Style? = null
	private var night = false
	private var started = false
	private var failed = false

	private var shown: Lines? = null

	/** On their way: they take the place of [shown]. */
	private var coming: Lines? = null

	/** No request before this time, after a failure that more requests do not mend. */
	private var holdUntil = 0L

	private val lookAgain = Runnable { look() }

	/** A style has loaded: the lines go into it. */
	fun addTo(style: Style, night: Boolean) {
		forget()
		this.style = style
		this.night = night
		look()
	}

	/** The style is gone, and the lines with it. */
	fun forget() {
		handler.removeCallbacks(lookAgain)
		shown?.let { Traffic.end(it.turn) }
		coming?.let { Traffic.end(it.turn) }
		shown = null
		coming = null
		style = null
	}

	/** The map is on the screen. */
	fun onStart() {
		started = true
		look()
	}

	/** The map is off the screen: nothing is asked for. */
	fun onStop() {
		started = false
		handler.removeCallbacks(lookAgain)
	}

	/** The switch in the layers sheet or the key has changed. */
	fun onSetting() {
		holdUntil = 0L
		clear()
		look()
	}

	/**
	 * Takes the lines off a map that has parts it cannot draw, while there is no connection: tiles of traffic
	 * would be among those parts, and the map would be said to lack something it has. True if there were any.
	 */
	fun giveWay(): Boolean {
		if (shown == null && coming == null) {
			return false
		}
		clear()
		tell(Traffic.State.NO_CONNECTION)
		return true
	}

	/** Every some seconds while traffic is on: fetches the lines where there are none, or old ones. */
	private fun look() {
		handler.removeCallbacks(lookAgain)
		val style = style ?: return
		if (!started || failed) {
			return
		}
		if (!Traffic.isOn(app)) {
			clear()
			tell(Traffic.State.OFF)
			return
		}
		handler.postDelayed(lookAgain, LOOK_MILLIS)
		val now = SystemClock.uptimeMillis()
		if (!app.settings.isInternetConnectionAvailable(true)) {
			clear()
			tell(Traffic.State.NO_CONNECTION)
			return
		}
		if (coming.let { it != null && now - it.since >= COMES_MILLIS }) {
			settle()
		}
		val shown = shown
		if (coming == null && shown != null && shown.turn.good.get() > 0) {
			// Tiles that were late have come after all
			tell(Traffic.State.SHOWN)
		}
		if (coming != null || now < holdUntil) {
			return
		}
		if (Traffic.family == null) {
			clear()
			if (Traffic.state.value != Traffic.State.USED_UP) {
				tell(Traffic.State.KEY_REFUSED)
			}
			return
		}
		if (shown == null) {
			fetch(style, now)
		} else {
			// Where nothing came at all the next go is sooner
			val old = if (shown.turn.asked.get() > 0 && shown.turn.good.get() == 0) AGAIN_MILLIS else FRESH_MILLIS
			if (now - shown.since >= old && !isMoving()) {
				fetch(style, now)
			}
		}
	}

	/** A frame of the map has been drawn, [fully] with all there is to draw. */
	fun onFrame(fully: Boolean) {
		val turn = coming?.turn ?: return
		if (fully && turn.asked.get() > 0 && turn.open.get() == 0) {
			settle()
		}
	}

	private fun fetch(style: Style, now: Long) {
		val turn = Traffic.begin(Traffic.family ?: return)
		val source = SOURCE + turn.number
		val flow = "$source-flow"
		val closed = "$source-closed"
		val lines = Lines(turn, source, listOf(flow, closed), now)
		coming = lines
		if (shown == null) {
			tell(Traffic.State.LOADING)
		}
		try {
			val tiles = TileSet(TILE_JSON, Traffic.address(turn))
			tiles.setMinZoom(LEAST_ZOOM)
			tiles.setMaxZoom(MOST_ZOOM)
			style.addSource(VectorSource(source, tiles).also { sparing(it) })
			style.addLayerBelow(LineLayer(flow, source).withSourceLayer(TILE_LAYER).withProperties(
				PropertyFactory.lineColor(Expression.raw(if (night) COLOUR_DARK else COLOUR_LIGHT)),
				PropertyFactory.lineWidth(Expression.raw(WIDTH)),
				PropertyFactory.lineOffset(Expression.raw(OFFSET)),
				// Where lines lie over each other the slowest shows
				PropertyFactory.lineSortKey(Expression.raw(ORDER)),
				PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
				PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
			).withFilter(Expression.raw(OPEN_ROADS)), UNDER)
			style.addLayerBelow(LineLayer(closed, source).withSourceLayer(TILE_LAYER).withProperties(
				PropertyFactory.lineColor(if (night) CLOSED_DARK else CLOSED_LIGHT),
				PropertyFactory.lineWidth(Expression.raw(WIDTH)),
				PropertyFactory.lineOffset(Expression.raw(OFFSET)),
				PropertyFactory.lineDasharray(CLOSED_DASHES)
			).withFilter(Expression.raw(CLOSED_ROADS)), UNDER)
		} catch (e: RuntimeException) {
			// The map goes on without
			failed = true
			clear()
			tell(Traffic.State.OFF)
			LOG.error("Map engine: does not draw the traffic", e)
		}
	}

	/** No more requests than the map on the screen needs, and nothing of them on the disk. */
	private fun sparing(source: StyleSource) {
		source.setVolatile(true)
		source.setPrefetchZoomDelta(0)
	}

	/**
	 * The lines on their way have come, or have had their time: they show from here on, and the old ones go.
	 * Where nothing came the old ones stay, unless they are too old to be told.
	 */
	private fun settle() {
		val fresh = coming ?: return
		coming = null
		val old = shown
		val now = SystemClock.uptimeMillis()
		val turn = fresh.turn
		val empty = turn.asked.get() > 0 && turn.good.get() == 0
		Traffic.settled(turn)
		val failure = Traffic.failureOf(turn)
		if (empty && turn.isRefused && Traffic.family != null) {
			// TomTom has two services with the same tiles, and the key can be one for the other
			remove(fresh)
			LOG.info("Map engine: no traffic from ${turn.family} for this key, ${Traffic.family} is asked")
			handler.post(lookAgain)
			return
		}
		// The next request gets the same answer. Not for ever: the service may have been wrong about a key
		val refused = failure == Traffic.State.KEY_REFUSED || failure == Traffic.State.USED_UP
		if (refused) {
			holdUntil = now + if (failure == Traffic.State.USED_UP) USED_UP_MILLIS else REFUSED_MILLIS
		}
		if (!empty) {
			shown = fresh
			old?.let { remove(it) }
		} else if (old != null && now - old.since < OLD_MILLIS) {
			remove(fresh)
			if (!refused) {
				holdUntil = now + AGAIN_MILLIS
			}
		} else {
			old?.let { remove(it) }
			// What was refused is taken off, so that no further tile is asked for as the map moves
			shown = if (refused) null else fresh
			if (refused) {
				remove(fresh)
			}
		}
		tell(if (empty) failure ?: Traffic.State.NO_ANSWER else Traffic.State.SHOWN)
		// Without the address: it names the tiles, and so the place
		LOG.info("Map engine: traffic, turn ${turn.number}: ${turn.good.get()} of ${turn.asked.get()} tiles came "
				+ "after ${now - fresh.since} ms" + (failure?.let { ", a request failed: $it" } ?: ""))
	}

	private fun clear() {
		if (shown == null && coming == null) {
			return
		}
		shown?.let { remove(it) }
		coming?.let { remove(it) }
		shown = null
		coming = null
		LOG.info("Map engine: traffic is off the map")
	}

	private fun remove(lines: Lines) {
		Traffic.end(lines.turn)
		val style = style ?: return
		try {
			lines.layers.forEach { style.removeLayer(it) }
			style.removeSource(lines.source)
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: lines of traffic stay on the map", e)
		}
	}

	private fun tell(state: Traffic.State) {
		if (Traffic.state.value != state) {
			Traffic.state.value = state
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(EngineTraffic::class.java)

		const val SOURCE = "mapsand-traffic-"

		/** The layer of the style they lie under: the arrows of one-way streets, the first over the roads. */
		const val UNDER = "road-oneway"

		const val TILE_JSON = "2.2.0"
		const val TILE_LAYER = "Traffic flow"

		/** From further out the tiles are empty. */
		const val LEAST_ZOOM = 5f

		/** Closer up the tiles of this zoom are laid out larger: the lines have all their bends there. */
		const val MOST_ZOOM = 16f

		const val LOOK_MILLIS = 5_000L

		/** How long lines show before they are fetched anew. */
		const val FRESH_MILLIS = 120_000L

		/** The same where nothing came. */
		const val AGAIN_MILLIS = 20_000L

		/** Lines older than this are taken off where no new ones come. */
		const val OLD_MILLIS = 600_000L

		/** Lines on their way show after this long at the latest, as many as have come. */
		const val COMES_MILLIS = 12_000L

		/** After an answer that says no. */
		const val REFUSED_MILLIS = 900_000L

		/** The same where it only was too much at once. If it was too much for the month, [Traffic.family] is none then. */
		const val USED_UP_MILLIS = 60_000L

		// TomTom's two services have the same tiles, with other names for what is in them

		/** The speed as a share of what the road allows without traffic. The steps are those TomTom's own map has. */
		private const val LEVEL = """["coalesce",["get","traffic_level"],["get","relative_speed"],1]"""
		const val COLOUR_LIGHT = """["step",$LEVEL,"#8f1d17",0.15,"#e23b30",0.35,"#f39c1f",0.75,"#3aae6f"]"""
		const val COLOUR_DARK = """["step",$LEVEL,"#a3352f",0.15,"#e0574d",0.35,"#d9922e",0.75,"#3f9d6b"]"""
		const val ORDER = """["-",1,$LEVEL]"""
		const val CLOSED_LIGHT = "#8f1d17"
		const val CLOSED_DARK = "#d3746d"
		val CLOSED_DASHES = arrayOf(1.2f, 1.2f)
		const val CLOSED_ROADS = """["has","road_closure"]"""
		const val OPEN_ROADS = """["!",["has","road_closure"]]"""

		/** How wide the line of a road is against that of an ordinary one. */
		private const val RANK = """["match",["coalesce",["get","road_type"],["get","road_category"],""],""" +
				"""["Motorway","International road","Major road","motorway","trunk","primary"],1.25,""" +
				"""["Secondary road","Connecting road","secondary","tertiary"],1,0.75]"""

		/** A road that goes both ways has two lines, one for each. That of a one-way road is wider. */
		private const val BOTH_WAYS =
			"""["any",["has","part_of_two_way_road"],["==",["get","traffic_road_coverage"],"one_side"]]"""
		private const val SHARE = """["*",$RANK,["case",$BOTH_WAYS,1,1.6]]"""

		/** To the right of the way the line runs, which is the way its cars go; to the left where they drive there. */
		private const val SIDE = """["*",$RANK,["case",$BOTH_WAYS,["case",["has","left_hand_traffic"],-1,1],0]]"""

		// In dp by zoom, for a line of the common rank
		const val WIDTH = """["interpolate",["exponential",1.5],["zoom"],5,["*",$SHARE,0.8],10,["*",$SHARE,1.3],""" +
				"""13,["*",$SHARE,2],15,["*",$SHARE,3],17,["*",$SHARE,5],20,["*",$SHARE,13]]"""
		const val OFFSET = """["interpolate",["exponential",1.5],["zoom"],5,["*",$SIDE,0.5],10,["*",$SIDE,0.9],""" +
				"""13,["*",$SIDE,1.4],15,["*",$SIDE,2.3],17,["*",$SIDE,4.2],20,["*",$SIDE,12]]"""
	}
}
