package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.text.TextRunShaper
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import net.osmand.PlatformUtil
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * The letters of the map in the phone's own font, the one that the rest of the app is written in.
 *
 * The engine writes with no font: it asks for files of 256 letters each ([LetterFile]), and the style's address for them leads to OpenFreeMap,
 * which has them in Noto Sans, light, bold and italic. Here such files are made from what the phone writes with: those of western Europe
 * within the first second after the app was installed, the rest behind the map's back. They stay in a folder of the app for as long as the
 * phone's font is the same. A letter needs no network then, neither for the first map nor for one that was saved.
 *
 * Scripts whose letters change with their neighbours (those of India, Thai, Burmese) cannot be made ahead. The engine writes them by itself, with the
 * file of the phone's font for each. Those of China, Japan and Korea it takes from the phone anyhow.
 *
 * Until the first files are there the map is written as OpenFreeMap has it, and so it is before Android 12, where a font does not tell its file.
 */
internal object PhoneLetters {
	private val LOG = PlatformUtil.getLog(PhoneLetters::class.java)

	/** How the map writes: the font of the style, and what takes its place. Google's map has no letters bolder than medium. */
	private enum class Hand(val remote: String, val weight: Int, val isItalic: Boolean) {
		PLAIN("Noto Sans Regular", 400, false),
		STRONG("Noto Sans Bold", 500, false),
		SLANTED("Noto Sans Italic", 400, true);

		val folder = name.lowercase()
	}

	private class Made(val folder: File, val faces: String)

	@Volatile
	private var made: Made? = null

	/** The first files are on their way: a style that is to be loaded had better wait for a moment. */
	@Volatile
	var isBeingMade = false
		private set

	/** The map can be written in them. */
	val areThere get() = made != null

	/** As the engine is made, which is once for each start of the app: what is missing is made on a thread of its own. */
	fun begin(context: Context) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || isBeingMade || areThere) {
			return
		}
		isBeingMade = true
		val app = context.applicationContext
		thread(name = "mapsand-letters", isDaemon = true) {
			try {
				make(app)
			} catch (e: IOException) {
				LOG.warn("Map engine: no letters of the phone's own font", e)
			} catch (e: RuntimeException) {
				LOG.warn("Map engine: no letters of the phone's own font", e)
			} finally {
				isBeingMade = false
			}
		}
	}

	/** The style with these letters in place of its own, if they are there. */
	fun into(style: String): String {
		val from = made ?: return style
		val told = GLYPHS_TOLD.find(style) ?: return style
		var text = style.replaceRange(told.groups[1]!!.range, "file://${from.folder.path}/{fontstack}/{range}.pbf")
		for (hand in Hand.entries) {
			text = text.replace("\"${hand.remote}\"", "\"${hand.folder}\"")
		}
		return if (from.faces.isEmpty()) text else text.replaceFirst(GLYPHS, "\"font-faces\":${from.faces},$GLYPHS")
	}

	@RequiresApi(Build.VERSION_CODES.S)
	private fun make(app: Context) {
		val began = SystemClock.elapsedRealtime()
		val pens = Hand.entries.map(::Pen)
		val all = File(app.noBackupFilesDir, FOLDER)
		val folder = File(all, "$FORMAT-" + Integer.toHexString(pens.map { it.look() }.hashCode()))
		var count = 0
		for (first in FIRST) {
			count += pens.sumOf { write(folder, it, first) }
		}
		made = Made(folder, facesOf(pens.first()))
		isBeingMade = false
		val soon = SystemClock.elapsedRealtime() - began
		Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
		for (first in EUROPE) {
			count += pens.sumOf { write(folder, it, first) }
		}
		// Of the others one hand does for all
		for (first in WORLD) {
			count += write(folder, pens.first(), first)
			val plain = fileOf(folder, pens.first().hand, first)
			for (pen in pens.drop(1)) {
				val file = fileOf(folder, pen.hand, first)
				if (!file.exists()) {
					save(file, plain.readBytes())
				}
			}
		}
		all.listFiles()?.filter { it != folder }?.forEach { it.deleteRecursively() }
		if (count > 0) {
			LOG.info("Map engine: $count letters made from the phone's own font, the first of them in $soon ms, all in "
					+ "${SystemClock.elapsedRealtime() - began} ms")
		}
	}

	/** One file of letters, if it is not there yet: how many are in it. One without any is written too, or the engine would go on asking. */
	private fun write(folder: File, pen: Pen, first: Int): Int {
		val file = fileOf(folder, pen.hand, first)
		if (file.exists()) {
			return 0
		}
		val letters = LetterFile(pen.hand.folder, first)
		for (code in first until first + LetterFile.LETTERS) {
			if (isLetter(code)) {
				pen.draw(code)?.let(letters::add)
			}
		}
		save(file, letters.toBytes())
		return letters.count
	}

	private fun fileOf(folder: File, hand: Hand, first: Int) = File(folder, "${hand.folder}/$first-${first + LetterFile.LETTERS - 1}.pbf")

	/** The engine may be reading: it finds all of the file or none. */
	private fun save(file: File, bytes: ByteArray) {
		file.parentFile?.mkdirs()
		val draft = File(file.path + ".new")
		draft.writeBytes(bytes)
		if (!draft.renameTo(file)) {
			draft.delete()
			throw IOException("${file.name} could not be written")
		}
	}

	private fun isLetter(code: Int) = when (Character.getType(code).toByte()) {
		Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> false
		else -> NONE.none { code in it } && CHANGING.none { code in it.range }
	}

	/** The files of the phone's fonts for the scripts that the engine has to write by itself, as the style wants them: for each hand the same. */
	@RequiresApi(Build.VERSION_CODES.S)
	private fun facesOf(pen: Pen): String {
		val faces = CHANGING.mapNotNull { script ->
			pen.fontOf(script.sample)?.let {
				String.format(java.util.Locale.US, """{"url":"file://%s","unicode-range":["U+%04X-%04X"]}""", it.path, script.range.first, script.range.last)
			}
		}
		return if (faces.isEmpty()) "" else Hand.entries.joinToString(",", "{", "}") { "\"${it.folder}\":" + faces.joinToString(",", "[", "]") }
	}

	/** Draws the letters of one hand, for one thread. */
	private class Pen(val hand: Hand) {
		private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
			typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(Typeface.SANS_SERIF, hand.weight, hand.isItalic) else Typeface.SANS_SERIF
			textSize = (DrawnLetter.EM * SCALE).toFloat()
			hinting = Paint.HINTING_OFF
			color = Color.BLACK
		}
		private val box = Rect()

		// Only for whoever has something to draw, which is not each start of the app
		private val bitmap by lazy { Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ALPHA_8) }
		private val canvas by lazy { Canvas(bitmap) }
		private val covered by lazy { ByteBuffer.allocate(bitmap.rowBytes * SIDE) }

		/** Something that is another number for another font. */
		fun look(): Int {
			paint.getTextBounds(SAMPLE, 0, SAMPLE.length, box)
			return listOf(paint.measureText(SAMPLE), box.toShortString()).hashCode()
		}

		/** Null for what no font of the phone has. */
		fun draw(code: Int): DrawnLetter? {
			val text = String(Character.toChars(code))
			if (!paint.hasGlyph(text)) {
				return null
			}
			paint.getTextBounds(text, 0, text.length, box)
			val advance = (paint.measureText(text) / SCALE).roundToInt()
			if (box.isEmpty) {
				return DrawnLetter(code, 0, 0, 0, -DrawnLetter.LINE, advance, covered.array(), bitmap.rowBytes)
			}
			val left = Math.floorDiv(box.left, SCALE)
			val right = -Math.floorDiv(-box.right, SCALE)
			val top = -Math.floorDiv(box.top, SCALE)
			val foot = Math.floorDiv(-box.bottom, SCALE)
			val edge = DrawnLetter.EDGE
			if ((right - left + 2 * edge) * SCALE > SIDE || (top - foot + 2 * edge) * SCALE > SIDE) {
				return null
			}
			bitmap.eraseColor(Color.TRANSPARENT)
			canvas.drawText(text, ((edge - left) * SCALE).toFloat(), ((edge + top) * SCALE).toFloat(), paint)
			covered.rewind()
			bitmap.copyPixelsToBuffer(covered)
			return DrawnLetter(code, right - left, top - foot, left, top - DrawnLetter.LINE, advance, covered.array(), bitmap.rowBytes)
		}

		/** The file that the phone takes a letter from, if the engine can read it: not one of several fonts in a file. */
		@RequiresApi(Build.VERSION_CODES.S)
		fun fontOf(letter: Char): File? {
			val glyphs = TextRunShaper.shapeTextRun(letter.toString(), 0, 1, 0, 1, 0f, 0f, false, paint)
			if (glyphs.glyphCount() == 0 || !paint.hasGlyph(letter.toString())) {
				return null
			}
			val font = glyphs.getFont(0)
			return font.file?.takeIf { font.ttcIndex == 0 && it.canRead() && it.path.none { c -> c == '"' || c == '\\' || c == ' ' || c == '%' } }
		}
	}

	/** A script of which each letter looks as its neighbours want it, and one of its letters. */
	private class Script(val range: IntRange, val sample: Char)

	private val CHANGING = listOf(Script(0x0900..0x097F, '\u0915'), Script(0x0980..0x09FF, '\u0995'), Script(0x0A00..0x0A7F, '\u0A15'),
		Script(0x0A80..0x0AFF, '\u0A95'), Script(0x0B00..0x0B7F, '\u0B15'), Script(0x0B80..0x0BFF, '\u0B95'), Script(0x0C00..0x0C7F, '\u0C15'),
		Script(0x0C80..0x0CFF, '\u0C95'), Script(0x0D00..0x0D7F, '\u0D15'), Script(0x0D80..0x0DFF, '\u0D9A'), Script(0x0E00..0x0E7F, '\u0E01'),
		Script(0x0E80..0x0EFF, '\u0E81'), Script(0x0F00..0x0FFF, '\u0F40'), Script(0x1000..0x109F, '\u1000'), Script(0x1780..0x17FF, '\u1780'))

	/** Which files are made, each by its first letter: what a map of western Europe cannot be written without, with the dashes and quotes. */
	private val FIRST = listOf(0x0000, 0x0100, 0x2000)

	/** The rest of the Latin letters, the Greek and the Cyrillic ones, numbers and arrows. */
	private val EUROPE = listOf(0x0200, 0x0300, 0x0400, 0x1E00, 0x1F00, 0x2100, 0x2200)

	/**
	 * All others that the engine may ask for: Armenian, Hebrew, Georgian, Ethiopic, Cherokee, Arabic with its shapes at the end, and what stands between the words of
	 * China and Japan. It takes the signs of those, and of Korea, from the phone by itself.
	 */
	private val WORLD = ((0x0500..0x3300 step 0x0100) + (0xA000..0xAB00 step 0x0100) + (0xF900..0xFF00 step 0x0100)) - FIRST - EUROPE

	/** The small pictures that a phone has in colour, and the thousand signs of the Yi, whom the map writes in Latin letters. */
	private val NONE = listOf(0x2600..0x27BF, 0x2B00..0x2BFF, 0xA000..0xA4CF)

	private const val SCALE = DrawnLetter.SCALE

	/** The largest letter with what lies around it, as it is drawn. */
	private const val SIDE = 360

	private const val GLYPHS = "\"glyphs\""
	private val GLYPHS_TOLD = Regex("$GLYPHS\\s*:\\s*\"([^\"]*)\"")
	private const val FOLDER = "map-letters"

	/** To be counted up when the files are made another way. */
	private const val FORMAT = 1
	private const val SAMPLE = "Hamburgefonstiv ÄßøłŁžğİ ΑβγΩ Жщяю 0123456789 &–’"
}
