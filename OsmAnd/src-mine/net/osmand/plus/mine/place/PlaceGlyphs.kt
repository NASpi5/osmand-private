package net.osmand.plus.mine.place

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import net.osmand.data.Amenity
import net.osmand.plus.R
import net.osmand.plus.render.RenderingIcons
import kotlin.math.min

/**
 * The pictures of the kinds of places: one simple shape for each, made for small signs, whoever shows it: the signs of the
 * map, the pins of a search, the rows of a list. OsmAnd's own icons are drawings in two tones, and at the size of a sign on
 * the map little of them is left to tell. mine_glyphs.txt has the shapes, and the words that each goes by.
 */
class PlaceGlyphs private constructor(private val app: Context) {

	/** [data]: its outline as SVG has it, on a square of [SQUARE]. */
	class Glyph(val name: String, private val data: String) {

		private val path: Path by lazy { PathParser().parsePathString(data).toPath().asAndroidPath() }

		/** On a square of [side] pixels around this point. The signs of the map are drawn on a thread of their own. */
		fun draw(canvas: Canvas, x: Float, y: Float, side: Float, paint: Paint) {
			canvas.save()
			canvas.translate(x - side / 2, y - side / 2)
			canvas.scale(side / SQUARE, side / SQUARE)
			synchronized(path) { canvas.drawPath(path, paint) }
			canvas.restore()
		}

		/** For where one of Android's pictures is wanted: in the colour it is tinted with. */
		fun asDrawable(): Drawable = Picture(this)
	}

	private class Picture(private val glyph: Glyph) : Drawable() {
		private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

		override fun draw(canvas: Canvas) =
			glyph.draw(canvas, bounds.exactCenterX(), bounds.exactCenterY(), min(bounds.width(), bounds.height()).toFloat(), paint)

		override fun setTintList(tint: ColorStateList?) {
			paint.color = tint?.defaultColor ?: Color.BLACK
			invalidateSelf()
		}

		override fun setAlpha(alpha: Int) {
			paint.alpha = alpha
		}

		override fun setColorFilter(filter: ColorFilter?) {
			paint.colorFilter = filter
		}

		@Deprecated("Android asks for it no more")
		override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
	}

	private val named = HashMap<String, Glyph>()
	private val exact = HashMap<String, Glyph>()

	/** What goes on after these letters has it too. */
	private val beginnings = HashMap<String, Glyph>()

	init {
		app.resources.openRawResource(R.raw.mine_glyphs).bufferedReader().useLines { lines ->
			for (line in lines) {
				if (line.startsWith('#')) {
					continue
				}
				val (name, words, _, data) = line.split('|')
				val glyph = Glyph(name, data)
				named[name] = glyph
				for (word in words.split(' ')) {
					if (word.endsWith('*')) beginnings[word.dropLast(1)] = glyph else exact[word] = glyph
				}
			}
		}
	}

	/** By its own name. */
	fun named(name: String): Glyph? = named[name]

	/** That of the first of these words which has one: "cafe", "amenity_cafe", "bicycle_parking_rack". */
	fun of(vararg words: String?): Glyph? = words.firstNotNullOfOrNull { if (it.isNullOrEmpty()) null else find(it) }

	/** Of a place of OsmAnd's maps. A restaurant that has pizza and little else has the picture of one. */
	fun of(place: Amenity): Glyph? {
		val type = place.subType.orEmpty().substringBefore(';')
		if (type in KITCHENS) {
			val cuisines = place.additionalInfoKeys.filter { it.startsWith(CUISINE) }
			if (cuisines.size <= FEW_CUISINES) {
				cuisines.firstNotNullOfOrNull { exact[it.removePrefix(CUISINE)] }?.let { return it }
			}
		}
		return of(type, RenderingIcons.getBigIconNameForAmenity(app, place))
	}

	private fun find(word: String): Glyph? {
		val bare = TAGS.firstOrNull { word.startsWith(it) }?.let { word.substring(it.length) }
		return exact[word] ?: bare?.let { exact[it] ?: begunBy(it) } ?: begunBy(word)
	}

	private fun begunBy(word: String): Glyph? =
		beginnings.entries.filter { word.startsWith(it.key) }.maxByOrNull { it.key.length }?.value

	companion object {
		/** How wide and how high the square is that their outlines are drawn on. */
		const val SQUARE = 15f

		private val KITCHENS = setOf("restaurant", "fast_food")
		private const val CUISINE = "cuisine_"
		private const val FEW_CUISINES = 2

		/** The keys of OpenStreetMap that OsmAnd's names for its icons begin with. */
		private val TAGS = listOf("amenity_", "shop_", "tourism_", "leisure_", "historic_", "railway_", "highway_", "aeroway_", "office_", "craft_", "natural_",
			"man_made_", "sport_", "building_", "public_transport_", "emergency_", "healthcare_", "religion_", "waterway_", "vending_")

		@Volatile
		private var all: PlaceGlyphs? = null

		/** Read once, by whoever needs them first. */
		fun of(context: Context): PlaceGlyphs = all ?: synchronized(this) { all ?: PlaceGlyphs(context.applicationContext).also { all = it } }
	}
}
