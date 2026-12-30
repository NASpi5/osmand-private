package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.appcompat.content.res.AppCompatResources
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mine.search.PinArt
import org.json.JSONObject
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.TreeSet
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Single marks on the new engine's map: the pin of the place that is open, the ends of a route and the stops
 * on it. What OsmAnd paints over the map comes to the screen a frame after the map while fingers move it;
 * these are the engine's, and stay on the map.
 *
 * OsmAnd's layers go on deciding what shows and where (ContextMenuLayer.drawContextMarker,
 * PointNavigationLayer.onDraw), and say so at each of their drawings. Here that is gathered, and the engine is
 * told when the layers have all drawn, if it has changed. A route ends at a red pin, the pin of a place, and
 * starts at a white dot with a dark ring, as the stops on it do with their numbers: not at OsmAnd's flags.
 * Beside a pin is the name of its place, and the small sign that the place may have of its own is gone under it.
 */
internal class EngineMarks(private val context: Context) {

	private val density = context.resources.displayMetrics.density
	private val densityDpi = context.resources.displayMetrics.densityDpi
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val art by lazy(LazyThreadSafetyMode.NONE) { PinArt(context, density, false, 1f) }

	private var style: Style? = null
	private var failed = false
	private val images = HashSet<String>()

	// The pin as it is before OsmAnd's scale of the map's signs: OsmAnd's own engine has it as a picture
	private val pinWidth: Int
	private val pinHeight: Int

	init {
		val pin = AppCompatResources.getDrawable(context, R.drawable.map_pin_context_menu)
		pinWidth = pin?.minimumWidth ?: 0
		pinHeight = pin?.minimumHeight ?: 0
	}

	// What the layers have asked for since they last all drew, and what the engine was last told
	private val asked = StringBuilder()
	private var count = 0
	private var kinds = 0
	private var told = ""
	private var toldKinds = 0

	/** Where red pins stand: as asked for, and as the layers with small signs know it. */
	private val pinned = TreeSet<String>()
	private var cleared = emptySet<String>()

	/** A style has loaded, which has a layer for the marks. They show at OsmAnd's next drawing. */
	fun addTo(style: Style) {
		forget()
		if (!failed) {
			this.style = style
		}
	}

	/** The style is gone, and the marks with it: they are told again when OsmAnd next draws. */
	fun forget() {
		style = null
		images.clear()
		asked.setLength(0)
		count = 0
		kinds = 0
		told = ""
		toldKinds = 0
		pinned.clear()
		cleared = emptySet()
	}

	/**
	 * The pin of the place that is open, [width] by [height] pixels as OsmAnd would paint it, its foot on the
	 * place. False if the engine cannot draw it: OsmAnd paints it then.
	 */
	fun showPin(latitude: Double, longitude: Double, width: Int, height: Int): Boolean {
		val style = style ?: return false
		return try {
			add(latitude, longitude, pin(style, width, height), BOTTOM, ORDER_PIN, KIND_PIN, EngineOverlays.openName)
			true
		} catch (e: RuntimeException) {
			give(e)
		}
	}

	/**
	 * Where a route starts, if not where the phone is, the stops on it and where it ends, [scale] times as
	 * large as they are. False if the engine cannot draw them: OsmAnd paints its flags then.
	 */
	fun showRouteEnds(start: TargetPoint?, stops: List<TargetPoint>, end: TargetPoint?, scale: Float): Boolean {
		val style = style ?: return false
		if (pinWidth <= 0) {
			return false
		}
		return try {
			if (start != null) {
				add(start.latitude, start.longitude, dot(style, scale, null), CENTRE, ORDER_START, KIND_START)
			}
			for ((index, stop) in stops.withIndex()) {
				add(stop.latitude, stop.longitude, dot(style, scale, (index + 1).toString()), CENTRE, ORDER_STOP, KIND_STOP)
			}
			if (end != null) {
				add(end.latitude, end.longitude, pin(style, (pinWidth * scale).toInt(), (pinHeight * scale).toInt()),
					BOTTOM, ORDER_END, KIND_END, end.originalPointDescription?.takeIf { !it.isLocation }?.name)
			}
			true
		} catch (e: RuntimeException) {
			give(e)
		}
	}

	/** OsmAnd's layers have all drawn: the engine is told what they asked for, if that has changed. */
	fun drawn() {
		val now = asked.toString()
		val nowKinds = kinds
		val nowPinned = pinned.toSet()
		asked.setLength(0)
		count = 0
		kinds = 0
		pinned.clear()
		if (now == told) {
			return
		}
		val style = style ?: return
		try {
			val source = style.getSourceAs<GeoJsonSource>(SOURCE) ?: return
			source.setGeoJson(EngineOverlays.collection(now))
			told = now
			if (nowPinned != cleared) {
				cleared = nowPinned
				clearUnderPins(style)
			}
		} catch (e: RuntimeException) {
			give(e)
			return
		}
		if (nowKinds != toldKinds) {
			toldKinds = nowKinds
			val names = ArrayList<String>()
			for ((kind, name) in KIND_NAMES.withIndex()) {
				if (nowKinds and (1 shl kind) != 0) {
					names.add(name)
				}
			}
			LOG.info("Map engine: marks on the map: " + if (names.isEmpty()) "none" else names.joinToString(", "))
		}
	}

	/** The engine does not draw the marks any more: OsmAnd paints them from its next drawing on. False. */
	private fun give(e: RuntimeException): Boolean {
		failed = true
		LOG.error("Map engine: does not draw the pin of a place and the ends of a route", e)
		try {
			style?.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(EngineOverlays.collection(""))
		} catch (gone: RuntimeException) {
			// With its style
		}
		forget()
		return false
	}

	/** A place that has a small sign of its own, a saved one or a marker, shows none where a red pin stands on it. */
	private fun clearUnderPins(style: Style) {
		val others = cleared.map { Expression.neq(Expression.get(AT), Expression.literal(it)) }
		val rule = if (others.isEmpty()) Expression.literal(true) else Expression.all(*others.toTypedArray())
		for (layer in SMALL_SIGNS) {
			style.getLayerAs<SymbolLayer>(layer)?.setFilter(rule)
		}
	}

	private fun add(latitude: Double, longitude: Double, image: String, anchor: String, order: Int, kind: Int, name: String? = null) {
		if (count++ > 0) {
			asked.append(',')
		}
		kinds = kinds or (1 shl kind)
		if (kind == KIND_PIN || kind == KIND_END) {
			pinned.add(EngineOverlays.spot(latitude, longitude))
		}
		asked.append("{\"type\":\"Feature\",\"properties\":{\"").append(ICON).append("\":").append(JSONObject.quote(image))
			.append(",\"").append(ANCHOR).append("\":\"").append(anchor)
			.append("\",\"").append(ORDER).append("\":").append(order)
		if (!name.isNullOrBlank()) {
			asked.append(",\"").append(NAME).append("\":").append(JSONObject.quote(name))
		}
		asked.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
			.append(longitude).append(',').append(latitude).append("]}}")
	}

	/** The name of the pin's image in the style, drawn into it when first asked for. */
	private fun pin(style: Style, width: Int, height: Int): String {
		val name = "$IMAGES/pin/$width/$height"
		if (images.add(name)) {
			put(style, name, art.chosen(width.coerceIn(1, MOST_PX), height.coerceIn(1, MOST_PX)))
		}
		return name
	}

	/** A white dot with a dark ring, with the number of a stop in it. */
	private fun dot(style: Style, scale: Float, label: String?): String {
		val name = "$IMAGES/dot/$scale/${label ?: ""}"
		if (images.add(name)) {
			val size = ceil((if (label == null) DOT_DP else STOP_DP) * density * scale).toInt().coerceIn(4, MOST_PX)
			val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
			val canvas = Canvas(bitmap)
			val middle = size / 2f
			val ring = RING_DP * density * scale
			paint.color = RING
			canvas.drawCircle(middle, middle, middle, paint)
			paint.color = Color.WHITE
			canvas.drawCircle(middle, middle, middle - ring, paint)
			if (label != null) {
				paint.color = RING
				paint.textAlign = Paint.Align.CENTER
				paint.typeface = Typeface.DEFAULT_BOLD
				paint.textSize = ((size - 2 * ring) * LABEL_SIZE).roundToInt().toFloat()
				canvas.drawText(label, middle, middle - (paint.descent() + paint.ascent()) / 2, paint)
			}
			put(style, name, bitmap)
		}
		return name
	}

	private fun put(style: Style, name: String, bitmap: Bitmap) {
		// The engine takes the size of an image on the screen from its density
		bitmap.density = densityDpi
		style.addImage(name, bitmap)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(EngineMarks::class.java)

		const val SOURCE = "mapsand-marks"
		const val IMAGES = "mapsand-mark"

		/** The layers whose places have small signs, and what these places tell of where they are. */
		val SMALL_SIGNS = arrayOf("mapsand-saved", "mapsand-marker", "mapsand-track-points")
		const val AT = "at"

		/** What a mark has for the style: its image, its name, where on the image the place is, and what lies over what. */
		const val NAME = "name"
		const val ICON = "icon"
		const val ANCHOR = "anchor"
		const val ORDER = "order"
		const val CENTRE = "center"
		const val BOTTOM = "bottom"
		const val ORDER_START = 1
		const val ORDER_STOP = 2
		const val ORDER_END = 3
		const val ORDER_PIN = 4

		/** For the log. */
		const val KIND_PIN = 0
		const val KIND_START = 1
		const val KIND_STOP = 2
		const val KIND_END = 3
		val KIND_NAMES = arrayOf("the pin of a place", "the start of a route", "a stop", "the end of a route")

		const val DOT_DP = 15f
		const val STOP_DP = 20f
		const val RING_DP = 3.5f
		const val LABEL_SIZE = 0.8f
		const val RING = 0xFF3C4043.toInt()
		const val MOST_PX = 512
	}
}
