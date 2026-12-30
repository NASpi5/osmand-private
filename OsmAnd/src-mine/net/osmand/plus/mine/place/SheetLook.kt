package net.osmand.plus.mine.place

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.updatePadding
import net.osmand.plus.R
import net.osmand.plus.mine.map.SheetHand
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.InsetsUtils
import kotlin.math.roundToInt

/**
 * How a place's sheet looks on an upright screen, at its three heights and between them, as in Google Maps.
 *
 * Full it ends a little under the status bar, with its round corners, and what is left of the map above it is a little darker. While its page is read
 * its name goes, and comes back small in a bar at its top; the round buttons stay where they are. Its row of buttons goes under that bar and in the
 * same measure rises at the foot of the screen. A sheet that came half up by itself has no more than its name and those buttons when it is low.
 *
 * All that goes by where the edge of the [sheet] is, and is worked out before each frame in which it is somewhere else. Nothing is laid out anew.
 *
 * [root]: all that the sheet has on the screen; [held]: where it can be; [isRaised]: it came half up by itself.
 */
class SheetLook(private val root: View, private val sheet: View, night: Boolean, private val held: SheetHand.Held, private val isRaised: () -> Boolean) {

	private val name: View = sheet.findViewById(R.id.context_menu_line1)
	private val buttons: View = sheet.findViewById(R.id.mine_place_buttons)
	private val row: View = sheet.findViewById(R.id.context_menu_buttons)
	private val page = sheet.findViewById<View>(R.id.context_menu_bottom_scroll).parent as View
	private val lines = views(R.id.context_menu_line2_layout, R.id.transport_badges_container, R.id.additional_info_row_container)

	/** Buttons and the like that are only there for some places, between those lines and the row. */
	private val others = views(R.id.title_button_container, R.id.download_buttons_container, R.id.title_bottom_button_container,
		R.id.additional_buttons_container, R.id.title_progress_container)

	private val bar: View = root.findViewById(R.id.context_menu_toolbar_container)
	private val barButtons: View = root.findViewById(R.id.mine_place_bar_buttons)

	/** They come in with the page under them. */
	private val barParts = listOf(R.id.mine_place_bar_ground, R.id.context_menu_toolbar_text, R.id.mine_place_bar_line).map { root.findViewById<View>(it) }
	private val foot: View = root.findViewById(R.id.mine_place_foot)
	private val shade = ColorDrawable(Color.BLACK).apply { alpha = 0 }

	private val density = root.resources.displayMetrics.density
	private val corner = CORNER_DP * density

	/** Around the sheet and around the bar, and one sees through it: a photo that went up behind the bar was a dark line above that. */
	private val line = (LINE_DP * density).toInt()

	/** How much of the sheet has gone up past where it ends. */
	private var gone = 0f
	private var lastY = Float.NaN
	private var isStale = true

	/** One that is low is taken half up by itself with all of its head. That goes on its way down from there. */
	private var hasStood = false

	/** From the sheet's edge at its full height to the status bar. */
	val strip = (STRIP_DP * density).roundToInt()

	/** Down to where the small bar takes the finger, from the sheet's edge at its full height. 0 while the sheet's own head is there. */
	val barHeight: Int get() = if (barButtons.visibility == View.VISIBLE) bar.height else 0

	/** By how much less of the sheet is to be seen when it is low than its whole head. */
	val hidden: Int
		get() = if (!hasStood || !isRaised() || others.any { it.visibility == View.VISIBLE }) 0
			else maxOf(0, row.top - bottomOf(name) - (LINE_GAP_DP * density).roundToInt())

	private val frames = ViewTreeObserver.OnPreDrawListener {
		val y = sheet.y
		if (isStale) {
			val inset = InsetsUtils.getSysBars(root.context, ViewCompat.getRootWindowInsets(root))?.bottom ?: 0
			if (foot.paddingBottom != inset) {
				foot.updatePadding(bottom = inset)
			}
		}
		if (isStale || y != lastY) {
			isStale = false
			lastY = y
			update(y)
		}
		true
	}
	private val layouts = ViewTreeObserver.OnGlobalLayoutListener { isStale = true }

	init {
		root.background = shade
		AndroidUtils.setBackground(root.context, barParts[0], night, R.drawable.bg_map_context_menu_light, R.drawable.bg_map_context_menu_dark)
		barParts[2].setBackgroundColor(ContextCompat.getColor(root.context, if (night) R.color.divider_color_dark else R.color.divider_color_light))
		foot.setBackgroundColor(ContextCompat.getColor(root.context, if (night) R.color.list_background_color_dark else R.color.list_background_color_light))
		bar.alpha = 1f
		sheet.outlineProvider = object : ViewOutlineProvider() {
			override fun getOutline(view: View, outline: Outline) {
				val top = gone.toInt() + line
				outline.setRoundRect(0, top, view.width, maxOf(view.height, top) + corner.toInt(), corner)
			}
		}
		// OsmAnd's fragment only hears of its end once the window has no part in it any more
		root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
			override fun onViewAttachedToWindow(view: View) {
				view.viewTreeObserver.addOnPreDrawListener(frames)
				view.viewTreeObserver.addOnGlobalLayoutListener(layouts)
			}

			override fun onViewDetachedFromWindow(view: View) {
				view.viewTreeObserver.removeOnPreDrawListener(frames)
				view.viewTreeObserver.removeOnGlobalLayoutListener(layouts)
			}
		})
	}

	/**
	 * What a page needs besides, for its last lines to be read above the buttons at the foot: nothing if it is so short that those stay where they are.
	 * [end]: where the sheet's edge is at the end of the page without that; [full]: at its full height.
	 */
	fun roomAtFoot(end: Int, full: Int): Int =
		if (row.visibility == View.VISIBLE && full - end > row.top + ROW_TOP_DP * density - bar.height) (FOOT_DP * density).roundToInt() else 0

	private fun update(y: Float) {
		val stops = held.stops
		hasStood = isRaised() && (hasStood || y <= (stops.half ?: stops.lowest))
		gone = maxOf(0f, stops.full - y)
		val isRead = gone > 0
		if (isRead || sheet.clipToOutline) {
			sheet.clipToOutline = isRead
			sheet.invalidateOutline()
		}

		// The round buttons go up with the head until they are where the bar has them
		val isAtBar = isRead && gone >= centreOf(buttons) - barButtons.top - barButtons.height / 2f
		show(bar, isRead)
		show(barButtons, isAtBar)
		show(buttons, !isAtBar)
		bar.translationY = (stops.full - bar.top).toFloat()
		name.alpha = 1 - part(gone, 8f, 28f)
		val small = part(gone, 20f, 40f)
		barParts.forEach { it.alpha = small }

		val risen = if (isRead && row.visibility == View.VISIBLE) ((stops.full + bar.height - y - row.top) / density - ROW_TOP_DP) / BUTTON_DP else 0f
		show(foot, risen > 0)
		foot.translationY = (1 - risen.coerceIn(0f, 1f)) * foot.height

		val half = stops.half ?: stops.lowest
		shade.alpha = (SHADE * if (half > stops.full) ((half - y) / (half - stops.full) * 5 - 4).coerceIn(0f, 1f) else 0f).roundToInt()

		val low = stops.low ?: half
		val hidden = hidden
		val shown = if (hidden == 0 || low <= half) 1f else ((low - y) / (low - half) * 2 - 1).coerceIn(0f, 1f)
		lines.forEach { it.alpha = shown }
		row.translationY = -hidden * (1 - shown)
		page.translationY = row.translationY
	}

	/** 0 up to [from], 1 from [to] on, in dp. */
	private fun part(value: Float, from: Float, to: Float): Float = ((value / density - from) / (to - from)).coerceIn(0f, 1f)

	private fun show(view: View, isShown: Boolean) {
		view.visibility = if (isShown) View.VISIBLE else View.INVISIBLE
	}

	private fun centreOf(view: View): Float = bottomOf(view) - view.height / 2f

	/** Below the sheet's edge. */
	private fun bottomOf(view: View): Int {
		var bottom = view.bottom
		var parent = view.parent
		while (parent is View && parent !== sheet) {
			bottom += parent.top
			parent = parent.parent
		}
		return bottom
	}

	private fun views(@IdRes vararg ids: Int): List<View> = ids.map { sheet.findViewById(it) }

	companion object {
		/** The buttons at the foot, with the line above them and what is left free around them. */
		const val FOOT_DP = 66f

		/** That of the sheet's own ground. */
		private const val CORNER_DP = 28f
		private const val LINE_DP = 1f
		private const val STRIP_DP = 8f
		/** From the name to the row of buttons, which has some more above it, where nothing else is between them. */
		private const val LINE_GAP_DP = 8f
		private const val ROW_TOP_DP = 4f
		private const val BUTTON_DP = 40f
		/** An eighth of black. */
		private const val SHADE = 0.12f * 255
	}
}
