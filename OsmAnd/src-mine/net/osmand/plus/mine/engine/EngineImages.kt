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
import net.osmand.plus.mine.directions.TimeArt
import net.osmand.plus.mine.place.PinShape
import net.osmand.plus.mine.place.PlaceGlyphs
import net.osmand.plus.mine.place.inkOn
import net.osmand.plus.mine.search.PinArt
import net.osmand.plus.mine.transit.LineArt
import net.osmand.plus.render.RenderingIcons
import kotlin.math.roundToInt

/**
 * The images the map style asks for by name, drawn when it first needs each: the signs of places with the pictures
 * of their kinds on them, the signs behind the numbers of roads and junctions, the arrows of one-way streets, the pins
 * and dots of a search, the ends of tracks, the rings beside the names of towns, the bubbles with the times of the
 * ways to go, the dots of those that are walked, the names of the lines of a journey. The names say what to draw, colours included;
 * mine-style/make_style.py writes them, [EngineOverlays.Saved] and [EngineOverlays.Markers] those of the signs of saved places
 * and markers, [EngineOverlays.Times] those of times and [EngineOverlays.Signs] those of lines.
 */
internal class EngineImages(private val context: Context) {

	private val density = context.resources.displayMetrics.density
	private val densityDpi = context.resources.displayMetrics.densityDpi
	private val pinArt by lazy(LazyThreadSafetyMode.NONE) { PinArt(context, density, false, 1f) }
	private val timeArt by lazy(LazyThreadSafetyMode.NONE) { TimeArt(context) }
	private val lineArt by lazy(LazyThreadSafetyMode.NONE) { LineArt(context) }
	private val glyphs by lazy(LazyThreadSafetyMode.NONE) { PlaceGlyphs.of(context) }

	/** The image of this name; null when the name is not one of ours. */
	fun draw(name: String): Bitmap? = try {
		when {
			name == DOT -> pinArt.dot
			name.startsWith(TURN_HEAD) -> turnHead(name.substring(TURN_HEAD.length).removePrefix("/"))
			name.startsWith(PIN) -> pinArt.pin(name.substring(PIN.length))
			name.startsWith(TRACK) -> trackEnd(name.substring(TRACK.length))
			name.startsWith(TOWN) -> town(name.split('/'))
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

	/**
	 * poi/shape/colour/subclass/class: a small pin whose foot is on the place (p), a disc (o) or a square (s) in the colour, with a white
	 * edge that keeps it apart from the map under it, and on it in white the picture of the kind of place.
	 */
	private fun place(parts: List<String>): Bitmap? {
		if (parts.size != 5) {
			return null
		}
		val isPin = parts[1] == "p"
		val shape = PinShape.SIGN
		val width = ((if (isPin) 2 * (shape.radius + PLACE_SHADE_DP) else PLACE_DP) * density).roundToInt()
		val height = ((if (isPin) shape.height + shape.radius + 2 * PLACE_SHADE_DP else PLACE_DP) * density).roundToInt()
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		// From here on in dp, and the middle of the sign is zero
		canvas.translate(width / 2f, if (isPin) height - (PLACE_SHADE_DP + shape.height) * density else height / 2f)
		canvas.scale(density, density)
		val colour = Color.parseColor("#" + parts[2])
		if (isPin) {
			canvas.save()
			canvas.translate(0f, shape.height)
			paint.style = Paint.Style.STROKE
			paint.strokeWidth = 2 * PLACE_SHADE_DP
			paint.color = PLACE_SHADE
			canvas.drawPath(shape.outline, paint)
			paint.style = Paint.Style.FILL
			paint.color = Color.WHITE
			canvas.drawPath(shape.outline, paint)
			canvas.restore()
			paint.color = colour
			canvas.drawCircle(0f, 0f, shape.radius - PIN_EDGE_DP, paint)
		} else {
			paint.color = Color.WHITE
			sign(canvas, PLACE_DP / 2, parts[1] == "s", paint)
			paint.color = colour
			sign(canvas, PLACE_DP / 2 - PLACE_EDGE_DP, parts[1] == "s", paint)
		}
		paint.color = inkOn(colour)
		picture(parts[3], parts[4], canvas, if (isPin) PIN_PICTURE_DP else PLACE_PICTURE_DP, paint)
		return bitmap
	}

	/** The picture of a kind of place around zero, on a square of [side] dp. A dot if there is none. */
	private fun picture(subclass: String, kind: String, canvas: Canvas, side: Float, paint: Paint) {
		// The tiles have offices that tell about something among these, with the sign of an office
		val glyph = if (kind == CHOSEN) glyphs.of(subclass) else glyphs.of(subclass.takeIf { kind != INFORMATION }, kind)
		val icon = when {
			glyph != null -> null
			kind == CHOSEN -> chosenIcon(subclass)
			else -> iconOf(kind, subclass)?.let { RenderingIcons.getBigIcon(context, it) }
		}
		when {
			glyph != null -> glyph.draw(canvas, 0f, 0f, side, paint)
			icon != null -> {
				// Android's pictures take whole numbers for their bounds
				canvas.scale(side / ICON_SIDE, side / ICON_SIDE)
				icon.mutate().apply {
					setTint(paint.color)
					setBounds(-ICON_SIDE / 2, -ICON_SIDE / 2, ICON_SIDE / 2, ICON_SIDE / 2)
					draw(canvas)
				}
			}
			else -> canvas.drawCircle(0f, 0f, PLACE_NO_PICTURE_DP, paint)
		}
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

	private fun sign(canvas: Canvas, half: Float, square: Boolean, paint: Paint) {
		if (square) {
			val corner = 2 * half * SQUARE_CORNER
			canvas.drawRoundRect(-half, -half, half, half, corner, corner, paint)
		} else {
			canvas.drawCircle(0f, 0f, half, paint)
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

	/** track/which: where a track starts, a triangle on green, and where it ends, a square on red. If that is one place it has both, side by side. */
	private fun trackEnd(which: String): Bitmap? {
		val colours = when (which) {
			"start" -> listOf(TRACK_START)
			"finish" -> listOf(TRACK_FINISH)
			"both" -> listOf(TRACK_START, TRACK_FINISH)
			else -> return null
		}
		val side = TRACK_END_DP
		val step = side - 2 * TRACK_END_EDGE_DP
		val width = side + step * (colours.size - 1)
		val bitmap = Bitmap.createBitmap((width * density).roundToInt(), (side * density).roundToInt(), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		canvas.scale(density, density)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = Color.WHITE
		canvas.drawRoundRect(0f, 0f, width, side, side / 2, side / 2, paint)
		for ((index, colour) in colours.withIndex()) {
			canvas.save()
			canvas.translate(side / 2 + index * step, side / 2)
			paint.color = colour
			canvas.drawCircle(0f, 0f, side / 2 - TRACK_END_EDGE_DP, paint)
			paint.color = Color.WHITE
			if (colour == TRACK_START) {
				canvas.drawPath(Path().apply {
					moveTo(-2.3f, -3.8f)
					lineTo(4f, 0f)
					lineTo(-2.3f, 3.8f)
					close()
				}, paint)
			} else {
				canvas.drawRoundRect(-3f, -3f, 3f, 3f, 0.6f, 0.6f, paint)
			}
			canvas.restore()
		}
		return bitmap
	}

	/** town/inside/edge: the ring where a town is, beside whose name it stands from far off. */
	private fun town(parts: List<String>): Bitmap? {
		if (parts.size != 3) {
			return null
		}
		val size = (TOWN_DP * density).roundToInt()
		val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val middle = size / 2f
		paint.color = Color.parseColor("#" + parts[2])
		canvas.drawCircle(middle, middle, middle, paint)
		paint.color = Color.parseColor("#" + parts[1])
		canvas.drawCircle(middle, middle, middle - TOWN_EDGE_DP * density, paint)
		return bitmap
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
	private fun turnHead(edge: String): Bitmap {
		val aside = if (edge.isEmpty()) 0f else TURN_HEAD_EDGE_DP * density
		val width = (TURN_HEAD_WIDTH_DP * density + 2 * aside).roundToInt()
		val height = (TURN_HEAD_HEIGHT_DP * density + aside).roundToInt()
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		val shape = Path()
		shape.moveTo(width / 2f, aside)
		shape.lineTo(width - aside, height.toFloat())
		shape.lineTo(aside, height.toFloat())
		shape.close()
		if (aside > 0) {
			// Not under its foot, where the line of the arrow comes in: the picture ends there
			paint.color = Color.parseColor(edge)
			paint.style = Paint.Style.STROKE
			paint.strokeJoin = Paint.Join.ROUND
			paint.strokeWidth = 2 * aside
			canvas.drawPath(shape, paint)
			paint.style = Paint.Style.FILL
		}
		paint.color = Color.WHITE
		canvas.drawPath(shape, paint)
		return bitmap
	}

	companion object {
		const val DOT = "mapsand-dot"
		const val TURN_HEAD = "mapsand-turn-head"
		const val PIN = "pin/"
		const val TRACK = "track/"
		val TRACK_ENDS = setOf("start", "finish", "both").mapTo(HashSet()) { TRACK + it }
		const val TOWN = "town/"
		const val STEP = "step/"

		/** What our own layers have for whatever is on the map: a pin without a sign, the point of a turn, and the dots of another way on foot. */
		val COMMON = setOf(PIN, DOT, TURN_HEAD, STEP + "#9ba0a6/#ffffff")
		const val TIME = "time/"

		/** The side of its place that the bubble with a time lies on. */
		const val TO_RIGHT = "right"
		const val TO_LEFT = "left"
		const val LINE = "line/"
		const val ARROW = "arrow/"
		const val POI = "poi/"
		const val SPOT = "dot/"

		/** The class of a sign for a place of a kind chosen to show, or for a saved one: its subclass is OsmAnd's name of its icon. */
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
		private const val TURN_HEAD_EDGE_DP = 2.5f

		private const val TRACK_END_DP = 18f
		private const val TRACK_END_EDGE_DP = 1.5f
		private const val TRACK_START = 0xFF23893F.toInt()
		private const val TRACK_FINISH = 0xFFD93025.toInt()

		private const val TOWN_DP = 7.5f
		private const val TOWN_EDGE_DP = 1.4f

		private const val STEP_DP = 10f
		private const val STEP_EDGE_DP = 1.5f

		private const val SPOT_DP = 7f

		/** A disc or a square, its white edge, and the square its picture is drawn on. */
		private const val PLACE_DP = 22f
		private const val PLACE_EDGE_DP = 1.5f
		private const val PLACE_PICTURE_DP = 13.6f
		private const val SQUARE_CORNER = 0.22f

		/** The same of a pin. Around its white there is a thin shade: the ground of the map is nearly white. */
		private const val PIN_EDGE_DP = 1.75f
		private const val PIN_PICTURE_DP = 13.2f
		private const val PLACE_SHADE_DP = 0.4f
		private const val PLACE_SHADE = 0x47000000

		/** The dot of a place that there is no picture for. */
		private const val PLACE_NO_PICTURE_DP = 3.3f
		private const val ICON_SIDE = 48
		private const val INFORMATION = "information"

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
