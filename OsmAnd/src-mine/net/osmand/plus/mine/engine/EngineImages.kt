package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.appcompat.content.res.AppCompatResources
import net.osmand.data.BackgroundType
import net.osmand.plus.R
import net.osmand.plus.mine.directions.TimeArt
import net.osmand.plus.mine.search.PinArt
import net.osmand.plus.mine.transit.LineArt
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.views.PointImageUtils
import kotlin.math.roundToInt

/**
 * The images the map style asks for by name, drawn when it first needs each: the signs of places with OsmAnd's
 * icons on them, the signs behind the numbers of roads and junctions, the arrows of one-way streets, the pins
 * and dots of a search, the signs of saved places, the flags of map markers, the bubbles with the times of the
 * ways to go, the dots of those that are walked, the names of the lines of a journey. The names say what to draw, colours included;
 * mine-style/make_style.py writes them, [EngineOverlays.Saved] those of saved places, [EngineOverlays.Markers]
 * those of markers, [EngineOverlays.Times] those of times and [EngineOverlays.Signs] those of lines.
 */
internal class EngineImages(private val context: Context) {

	private val density = context.resources.displayMetrics.density
	private val densityDpi = context.resources.displayMetrics.densityDpi
	private val pinArt by lazy(LazyThreadSafetyMode.NONE) { PinArt(context, density, false, 1f) }
	private val timeArt by lazy(LazyThreadSafetyMode.NONE) { TimeArt(context) }
	private val lineArt by lazy(LazyThreadSafetyMode.NONE) { LineArt(context) }

	/** The image of this name; null when the name is not one of ours. */
	fun draw(name: String): Bitmap? = try {
		when {
			name == DOT -> pinArt.dot
			name == TURN_HEAD -> turnHead()
			name.startsWith(PIN) -> pinArt.pin(name.substring(PIN.length))
			name.startsWith(SAVED) -> saved(name.split('/'))
			name.startsWith(MARKER) -> flag(name.substring(MARKER.length))
			name.startsWith(TRACK) -> trackEnd(name.substring(TRACK.length))
			name.startsWith(STEP) -> step(name.split('/'))
			name.startsWith(TIME) -> time(name.split('/', limit = 4))
			name.startsWith(LINE) -> line(name.split('/', limit = 3))
			name.startsWith(POI) -> place(name.split('/'))
			name.startsWith(SPOT) -> spot(name.substring(SPOT.length))
			name.startsWith(SHIELD) || name.startsWith(JUNCTION) -> shield(name.split('/'))
			name.startsWith(ONE_WAY) || name.startsWith(ARROW) -> oneWay(name.split('/'))
			else -> null
		// The engine reads from this how many pixels of the image make a point of the screen
		}?.also { it.density = densityDpi }
	} catch (e: IllegalArgumentException) {
		null
	}

	/** poi/shape/colour/subclass/class: a disc (o) or a square (s) in the colour, the icon of the place in white. */
	private fun place(parts: List<String>): Bitmap? {
		if (parts.size != 5) {
			return null
		}
		val size = (PLACE_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val area = RectF(0f, 0f, size.toFloat(), size.toFloat())
		val square = parts[1] == "s"
		// A white edge keeps the sign apart from the map under it
		paint.color = Color.WHITE
		sign(canvas, area, square, paint)
		area.inset(PLACE_EDGE_DP * density, PLACE_EDGE_DP * density)
		paint.color = Color.parseColor("#" + parts[2])
		sign(canvas, area, square, paint)

		val icon = if (parts[4] == CHOSEN) {
			chosenIcon(parts[3])
		} else {
			iconOf(parts[4], parts[3])?.let { RenderingIcons.getBigIcon(context, it) }
		}
		if (icon != null) {
			val half = (size * PLACE_ICON / 2).roundToInt()
			val middle = size / 2
			icon.mutate().apply {
				setTint(Color.WHITE)
				setBounds(middle - half, middle - half, middle + half, middle + half)
				draw(canvas)
			}
		} else {
			paint.color = Color.WHITE
			canvas.drawCircle(size / 2f, size / 2f, size * PLACE_NO_ICON / 2, paint)
		}
		return bitmap
	}

	/** dot/colour: a place for whose sign the map has no room. */
	private fun spot(colour: String): Bitmap {
		val size = (SPOT_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = Color.parseColor("#$colour")
		Canvas(bitmap).drawCircle(size / 2f, size / 2f, size / 2f, paint)
		return bitmap
	}

	private fun sign(canvas: Canvas, area: RectF, square: Boolean, paint: Paint) {
		if (square) {
			val corner = area.width() * SQUARE_CORNER
			canvas.drawRoundRect(area, corner, corner, paint)
		} else {
			canvas.drawOval(area, paint)
		}
	}

	/**
	 * OsmAnd's icon for a place of a kind chosen to show, by the name OsmAnd itself gives it: the large icon,
	 * or the small one, which is the one OsmAnd's own layer of these places draws and so is there for each.
	 */
	private fun chosenIcon(name: String): Drawable? {
		if (name.isEmpty()) {
			return null
		}
		RenderingIcons.getBigIcon(context, name)?.let { return it }
		val small = RenderingIcons.getResId(name)
		if (small != null) {
			return AppCompatResources.getDrawable(context, small)
		}
		return iconOf("", name)?.let { RenderingIcons.getBigIcon(context, it) }
	}

	/** OsmAnd's icon for a place of the map's tiles: these name the kind as OpenStreetMap's tags do, mostly. */
	private fun iconOf(kind: String, subclass: String): String? {
		if (kind == "railway" && subclass == "subway" && RenderingIcons.containsBigIcon("subway_station")) {
			return "subway_station"
		}
		for (value in arrayOf(subclass, kind)) {
			if (value.isEmpty()) {
				continue
			}
			for (key in TAG_KEYS) {
				val name = key + "_" + value
				if (RenderingIcons.containsBigIcon(name)) {
					return name
				}
			}
			if (RenderingIcons.containsBigIcon(value)) {
				return value
			}
		}
		return null
	}

	/**
	 * saved/colour/icon/shape: the sign of a saved place as OsmAnd's own map draws it, with its shadow. The
	 * colour has its opacity in front, the icon is the number of OsmAnd's picture, the shape the name of its
	 * BackgroundType.
	 */
	private fun saved(parts: List<String>): Bitmap? {
		if (parts.size != 4) {
			return null
		}
		val colour = parts[1].toLong(16).toInt()
		val icon = parts[2].toInt()
		val shape = BackgroundType.valueOf(parts[3])
		return PointImageUtils.getOrCreate(context, colour, true, false, icon, shape).getBigMergedBitmap(1f, false)
	}

	/** marker/icon: the flag of a map marker, OsmAnd's picture of this number as it is. */
	private fun flag(icon: String): Bitmap? = icon.toIntOrNull()?.let { picture(it) }

	/** track/which: OsmAnd's sign for the start of a track, for its end, or for both in one place. */
	private fun trackEnd(which: String): Bitmap? = when (which) {
		"start" -> picture(R.drawable.map_track_point_start)
		"finish" -> picture(R.drawable.map_track_point_finish)
		"both" -> picture(R.drawable.map_track_point_start_finish)
		else -> null
	}

	/** step/colour/edge: one of the dots of a way that is walked. */
	private fun step(parts: List<String>): Bitmap? {
		if (parts.size != 3) {
			return null
		}
		val size = (STEP_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val middle = size / 2f
		paint.color = Color.parseColor(parts[2])
		canvas.drawCircle(middle, middle, middle, paint)
		paint.color = Color.parseColor(parts[1])
		canvas.drawCircle(middle, middle, middle - STEP_EDGE_DP * density, paint)
		return bitmap
	}

	/** time/look/side/text: how long a way to go takes, in a bubble with its tip on the way. */
	private fun time(parts: List<String>): Bitmap? =
		if (parts.size == 4) timeArt.draw(parts[1], parts[2] == TO_RIGHT, parts[3]) else null

	/** line/colour/name: the name of a line of public transport on its colour. */
	private fun line(parts: List<String>): Bitmap? =
		if (parts.size == 3) lineArt.draw(Color.parseColor("#" + parts[1]), parts[2]) else null

	private fun picture(icon: Int): Bitmap? {
		val picture = AppCompatResources.getDrawable(context, icon) ?: return null
		val bitmap = Bitmap.createBitmap(picture.intrinsicWidth.coerceAtLeast(1),
			picture.intrinsicHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
		picture.setBounds(0, 0, bitmap.width, bitmap.height)
		picture.draw(Canvas(bitmap))
		return bitmap
	}

	/** shield/fill/edge/letters, or junction/...: the sign behind a number, as wide as that is long. */
	private fun shield(parts: List<String>): Bitmap? {
		if (parts.size != 4) {
			return null
		}
		val letters = (parts[3].toIntOrNull() ?: return null).coerceIn(1, SHIELD_MAX_LETTERS)
		val width = ((SHIELD_SIDES_DP + SHIELD_LETTER_DP * letters) * density).roundToInt()
		val height = (SHIELD_HEIGHT_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val edge = SHIELD_EDGE_DP * density
		val corner = SHIELD_CORNER_DP * density
		val area = RectF(edge / 2, edge / 2, width - edge / 2, height - edge / 2)
		paint.color = Color.parseColor("#" + parts[1])
		canvas.drawRoundRect(area, corner, corner, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = edge
		paint.color = Color.parseColor("#" + parts[2])
		canvas.drawRoundRect(area, corner, corner, paint)
		return bitmap
	}

	/**
	 * oneway/colour: the arrow of a one-way street. It points right: the style lays it along the street. The same
	 * for arrow/colour, the arrows along a track.
	 */
	private fun oneWay(parts: List<String>): Bitmap? {
		if (parts.size != 2) {
			return null
		}
		val width = (ONE_WAY_LENGTH_DP * density).roundToInt()
		val height = (ONE_WAY_HEIGHT_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = Color.parseColor("#" + parts[1])
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = ONE_WAY_LINE_DP * density
		paint.strokeCap = Paint.Cap.ROUND
		paint.strokeJoin = Paint.Join.ROUND
		val edge = paint.strokeWidth
		val middle = height / 2f
		val tip = width - edge
		val head = middle - edge
		val shape = Path()
		shape.moveTo(edge, middle)
		shape.lineTo(tip, middle)
		shape.moveTo(tip - head, middle - head)
		shape.lineTo(tip, middle)
		shape.lineTo(tip - head, middle + head)
		Canvas(bitmap).drawPath(shape, paint)
		return bitmap
	}

	/** The head of the arrow at a turn of the route: white, pointing up, its foot where the arrow's line ends. */
	private fun turnHead(): Bitmap {
		val width = (TURN_HEAD_WIDTH_DP * density).roundToInt()
		val height = (TURN_HEAD_HEIGHT_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = Color.WHITE
		val shape = Path()
		shape.moveTo(width / 2f, 0f)
		shape.lineTo(width.toFloat(), height.toFloat())
		shape.lineTo(0f, height.toFloat())
		shape.close()
		Canvas(bitmap).drawPath(shape, paint)
		return bitmap
	}

	companion object {
		const val DOT = "mapsand-dot"
		const val TURN_HEAD = "mapsand-turn-head"
		const val PIN = "pin/"
		const val SAVED = "saved/"
		const val MARKER = "marker/"
		const val TRACK = "track/"
		const val STEP = "step/"
		const val TIME = "time/"

		/** The side of its place that the bubble with a time lies on. */
		const val TO_RIGHT = "right"
		const val TO_LEFT = "left"
		const val LINE = "line/"
		const val ARROW = "arrow/"
		const val POI = "poi/"
		const val SPOT = "dot/"

		/** The class of a sign for a place of a kind chosen to show: its subclass is OsmAnd's name of its icon. */
		const val CHOSEN = "chosen"
		const val SHIELD = "shield/"
		const val ONE_WAY = "oneway/"
		const val JUNCTION = "junction/"

		/** How the name of a summit's sign ends: the style names it by the class the tiles give a summit. */
		private const val PEAK = "/peak"

		/** What the log says when the map first asks for an image of this name; null for most. */
		fun told(name: String): String? = when {
			name.startsWith(ONE_WAY) -> "the arrows of one-way streets"
			name.startsWith(JUNCTION) -> "the numbers of motorway junctions"
			name.startsWith(POI) && name.endsWith(PEAK) -> "the summits of mountains"
			else -> null
		}

		/** At the zoom where the arrow's line is 3 dp wide; the style makes it larger and smaller with the line. */
		private const val TURN_HEAD_WIDTH_DP = 11f
		private const val TURN_HEAD_HEIGHT_DP = 9f

		private const val STEP_DP = 10f
		private const val STEP_EDGE_DP = 1.5f

		private const val SPOT_DP = 7f

		private const val PLACE_DP = 22f
		private const val PLACE_EDGE_DP = 1.5f
		/** How much of the sign the icon takes, and the white dot of a place without one. */
		private const val PLACE_ICON = 0.62f
		private const val PLACE_NO_ICON = 0.3f
		private const val SQUARE_CORNER = 0.22f

		/** At zoom 18 of the engine; the style makes the arrow smaller further off and larger closer up. */
		private const val ONE_WAY_LENGTH_DP = 11f
		private const val ONE_WAY_HEIGHT_DP = 6f
		private const val ONE_WAY_LINE_DP = 1.3f

		private const val SHIELD_HEIGHT_DP = 16f
		private const val SHIELD_SIDES_DP = 8f
		private const val SHIELD_LETTER_DP = 6.4f
		private const val SHIELD_EDGE_DP = 1f
		private const val SHIELD_CORNER_DP = 3f
		private const val SHIELD_MAX_LETTERS = 6

		/** The tags of OpenStreetMap that OsmAnd's icons are named after, the likeliest first. */
		private val TAG_KEYS = arrayOf("amenity", "shop", "tourism", "leisure", "historic", "railway", "highway",
			"aeroway", "office", "craft", "natural", "man_made", "sport", "building", "public_transport",
			"emergency", "healthcare", "religion")
	}
}
