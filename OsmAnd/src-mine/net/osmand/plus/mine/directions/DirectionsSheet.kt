package net.osmand.plus.mine.directions

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.IdRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.map.keptComposeView
import net.osmand.plus.mine.transit.TransitPlanner
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenuFragment
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.cards.SimpleRouteCard
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import java.util.function.Consumer

/** What stands on the sheet itself, apart from the tabs and the list of ways. */
class DirectionsSheetState {
	var night by mutableStateOf(false)
	var title by mutableStateOf("")
	/** The sheet lies under the map. Not on a screen on its side, where it stands beside it. */
	var isUpright by mutableStateOf(true)
	/** A trip is under way, or was interrupted: the sheet is a look at what is left of it. */
	var isOnTrip by mutableStateOf(false)
	/** The trip that is planned sets off where the phone is. */
	var isFromHere by mutableStateOf(true)
	var isByCar by mutableStateOf(true)
	/** By public transport: OsmAnd's router has nothing to work out. */
	var isTransit by mutableStateOf(false)
	/** One of the journeys has the sheet to itself. */
	var isPage by mutableStateOf(false)
}

/**
 * The directions as Google Maps has them: a headline and the ways to travel with their times, the time that the chosen way takes
 * with when one gets there and what there is to know of it, and what to do next. So much shows at first, with most of the screen
 * left to the map and the ways on it; the rest is there once the sheet is pulled up ([RouteList]).
 *
 * The sheet is OsmAnd's, with its cards for all that is not a way to go. Ours stand in the place of its row of profiles, its row
 * of settings and its two buttons, which do their work from where they are not seen.
 */
class DirectionsSheet(private val activity: MapActivity, val tabs: ModeTabs, val list: RouteList, private val mapFit: MapFit,
	val transit: TransitPlanner, private val timeWindow: TimeWindow, val options: WayOptions, private val onLeave: () -> Unit) {

	private enum class Content { WAYS, JOURNEYS, OTHER }

	val state = DirectionsSheetState()

	private val app = activity.getApp()
	private val menu get() = activity.mapRouteInfoMenu
	private val head = lazy { keptComposeView(activity) { DirectionsHead(this) } }
	private val summary = lazy { keptComposeView(activity) { DirectionsSummary(this) }.apply { id = R.id.mine_directions_summary } }
	private val foot = lazy { keptComposeView(activity) { DirectionsFoot(this) }.apply { id = R.id.mine_directions_foot } }

	/** The view of OsmAnd's sheet that ours stand on. */
	private var sheet: View? = null
	private var content: Content? = null

	/** How high the sheet was with the list of the journeys, while the page of one is there. */
	private var listState = 0

	/** Where ours are before a sheet opens for the first time. */
	private var waiting: ViewGroup? = null

	/** Called each time OsmAnd brings its [sheet] up to date, before it puts its cards there. */
	fun show(sheet: View, night: Boolean, onChoose: Consumer<ApplicationMode>) {
		tabs.update(onChoose)
		val routing = app.routingHelper
		val mode = routing.appMode
		options.follow(mode)
		state.night = night
		state.title = titleOf(mode)
		state.isByCar = mode.isDerivedRoutingFrom(ApplicationMode.CAR)
		state.isTransit = routing.isPublicTransportMode
		state.isOnTrip = routing.isFollowingMode || routing.isPauseNavigation
		state.isFromHere = app.targetPointsHelper.pointToStart == null
		if (this.sheet !== sheet) {
			this.sheet = sheet
			content = null
			mapFit.forget()
			// A route that is known already comes with no word of its own, and the map is still where the place was
			list.wantsFit = true
			place(sheet)
		} else if (summary.value.layoutParams.height != summaryHeight()) {
			summary.value.layoutParams.height = summaryHeight()
			summary.value.requestLayout()
			fragment()?.updateLayout()
			list.wantsFit = true
		}
	}

	/**
	 * By bicycle there is a line more, on the roads of the way, and one of chips where some roads are to be avoided. Written in lines that grow with the size of the phone's letters.
	 */
	private fun summaryHeight(): Int =
		dp((SUMMARY_DP + (if (list.hasRoads) SUMMARY_LINE_DP else 0) + if (options.avoided.isEmpty()) 0 else CHIPS_DP) * maxOf(1f, activity.resources.configuration.fontScale))

	private fun titleOf(mode: ApplicationMode): String {
		val title = TITLES[mode]
		return if (title == null || !mode.userProfileName.isNullOrEmpty()) mode.toHumanString() else activity.getString(title)
	}

	/** Puts ours where they belong on a sheet that has just been made. */
	private fun place(sheet: View) {
		state.isUpright = AndroidUiHelper.isOrientationPortrait(activity)
		sizeHead(sheet)
		val row = sheet.findViewById<ViewGroup>(R.id.app_modes)
		(sheet.findViewById<View>(R.id.modes_layout_list_container).layoutParams as LinearLayout.LayoutParams).topMargin = dp(HEAD_TOP_DP)
		row.setPadding(0, 0, 0, 0)
		(row.layoutParams as FrameLayout.LayoutParams).apply {
			setMargins(0, 0, 0, 0)
			marginStart = 0
			marginEnd = 0
		}
		row.removeAllViews()
		row.addView(taken(head.value), LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
		listOf(R.id.app_modes_fold_container, R.id.app_modes_options_container, R.id.map_route_options).forEach { id ->
			sheet.findViewById<View>(id).visibility = View.GONE
		}
		sheet.findViewById<LinearLayout>(R.id.route_menu_top_shadow_all).addView(taken(summary.value), LinearLayout.LayoutParams(MATCH_PARENT, summaryHeight()))
		val buttons = sheet.findViewById<LinearLayout>(R.id.bottom_buttons_container)
		buttons.getChildAt(0).visibility = View.GONE
		buttons.addView(taken(foot.value), LinearLayout.LayoutParams(MATCH_PARENT, dp(FOOT_DP)))
		waiting?.let { (it.parent as? ViewGroup)?.removeView(it) }
		waiting = null
	}

	private fun taken(view: View): View = view.also { (it.parent as? ViewGroup)?.removeView(it) }

	private fun sizeHead(sheet: View) {
		val high = dp(if (state.isPage) HEAD_PAGE_DP else if (state.isUpright) HEAD_DP else HEAD_ASIDE_DP)
		HEADS.forEach { id ->
			val head = sheet.findViewById<View>(id)
			head.layoutParams.height = high
			head.requestLayout()
		}
	}

	/** The page of a journey takes the place of the list of them, with a head and a foot of its own, or the list comes back as it was. */
	fun showPage(isOpen: Boolean) {
		state.isPage = isOpen
		val sheet = sheet ?: return
		sizeHead(sheet)
		foot.value.visibility = if (isOpen || content == Content.WAYS) View.VISIBLE else View.GONE
		PAGE_PARTS.forEach { id ->
			sheet.findViewById<View>(id)?.apply {
				alpha = 0f
				animate().alpha(1f).setDuration(TURN_MILLIS).start()
			}
		}
		val fragment = fragment() ?: return
		fragment.stopPage()
		if (state.isUpright) {
			if (isOpen) {
				listState = fragment.currentMenuState
			}
			val next = if (isOpen || listState == 0) MenuState.HALF_SCREEN else listState
			while (fragment.currentMenuState < next && fragment.slideUp()) Unit
			while (fragment.currentMenuState > next && fragment.slideDown()) Unit
		}
		fragment.updateLayout()
		list.wantsFit = true
	}

	/** A tap on the lines of a journey, which can be pulled along and take it for that. */
	fun onHeadTapped() {
		fragment()?.onHeadTapped()
	}

	/** Called once OsmAnd has chosen its [cards]: a way to go is told on the sheet itself, and that is low then. */
	fun showCards(cards: List<BaseCard>) {
		sheet ?: return
		val first = cards.firstOrNull()
		val next = when {
			app.routingHelper.isPublicTransportMode -> Content.JOURNEYS
			first is SimpleRouteCard || first is RouteListCard && list.state.trouble == null -> Content.WAYS
			else -> Content.OTHER
		}
		val before = content
		if (next == before) {
			return
		}
		content = next
		if (next != Content.JOURNEYS) {
			transit.closePage()
		}
		summary.value.visibility = if (next == Content.WAYS) View.VISIBLE else View.GONE
		foot.value.visibility = if (next == Content.WAYS || state.isPage) View.VISIBLE else View.GONE
		val fragment = fragment() ?: return
		fragment.stopPage()
		if (state.isUpright) {
			if (next != Content.WAYS) {
				if (fragment.currentMenuState == MenuState.HEADER_ONLY) {
					fragment.slideUp()
				}
			} else if (before != null) {
				// Not when it opens: it may be a sheet that was up, and comes back so
				while (fragment.currentMenuState != MenuState.HEADER_ONLY && fragment.slideDown()) Unit
			}
		}
		fragment.updateLayout()
		// The map has more or less room now, and OsmAnd does not fit it to a sheet that it did not move itself
		list.wantsFit = true
	}

	/** Called before each frame of the window. */
	fun follow() {
		val sheet = sheet
		if (sheet == null || !sheet.isAttachedToWindow) {
			this.sheet = null
			content = null
			// Left with their sheet, or later, when that had made way for the map or for a place: the time that was asked for goes with them
			if (!app.routingHelper.isRoutePlanningMode && (sheet != null || list.asked.time.at != null)) {
				tabs.leave()
			}
			return
		}
		val fragment = fragment()?.takeIf { it.view === sheet && !it.isDismissing && it.headerViewHeight > 0 } ?: return
		val above = fragment.getMenuStatePosY(MenuState.HEADER_ONLY) - fragment.viewY
		list.state.isLow = state.isUpright && above < dp(LOW_DP)
		// The buttons are part of a sheet that is low, and stand over one that goes on under them
		sheet.findViewById<View>(R.id.buttons_shadow).alpha =
			if (state.isUpright) (above.toFloat() / dp(SHADOW_DP)).coerceIn(0f, 1f) else 1f
		if (list.wantsFit) {
			list.wantsFit = false
			fragment.fitRouteToMap()
		}
	}

	/** Lets ours be written once where nobody sees them: the first sheet is as quick then as those after it. */
	fun warmUp() {
		if (head.isInitialized()) {
			return
		}
		val views = listOf<View>(head.value, summary.value, foot.value, list.view())
		waiting = FrameLayout(activity).apply {
			visibility = View.INVISIBLE
			views.forEach { addView(it, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
			(activity.findViewById<View>(R.id.map_hud_container).parent as ViewGroup).addView(this, 0,
				FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		}
	}

	/** Back takes a sheet that was pulled up to where it came up to, as that of a place. False if it is no higher: then Back leaves the directions. */
	fun lower(): Boolean {
		val fragment = fragment() ?: return false
		val rest = if (content == Content.WAYS) MenuState.HEADER_ONLY else MenuState.HALF_SCREEN
		if (!state.isUpright || fragment.currentMenuState <= rest) {
			return false
		}
		fragment.openMenuScreen(rest, true)
		return true
	}

	/** The cross. On a trip only the look at it is over. */
	fun close() = if (state.isOnTrip) menu.hide() else onLeave()

	/** Those of the way of travelling. OsmAnd's own for a trip along a track, and by a service that has none of ours. */
	fun openOptions() {
		val isOurs = if (state.isTransit) tabs.openTransitOptions(state.night) else options.open(app.routingHelper.appMode, state.night, ::openMoreOptions)
		if (!isOurs) {
			openMoreOptions()
		}
	}

	private fun openMoreOptions() = press(R.id.app_modes_options)

	/** There is a way, or a journey, to hand to somebody else. */
	val canShare: Boolean get() = if (state.isTransit) transit.state.selected != null else list.state.run { trouble == null && lines.any { it.isRoute } }

	/** The one that is chosen, in words. */
	fun share() = if (state.isTransit) transit.share() else list.share()

	/** Asks when to go. There is no last connection for who needs none. */
	fun askTime() = if (state.isTransit) transit.askTime() else timeWindow.open(hasLast = false, state.night)

	/** Sets off, or goes on with a trip that was interrupted. */
	fun start() = press(R.id.start_button)

	fun stop() = press(R.id.cancel_button)

	/** OsmAnd's own button does the work. */
	private fun press(@IdRes id: Int) {
		sheet?.findViewById<View>(id)?.callOnClick()
	}

	private fun fragment(): MapRouteInfoMenuFragment? = menu.findMenuFragment()?.get()

	private fun dp(value: Number): Int = AndroidUtils.dpToPx(activity as Context, value.toFloat())

	internal companion object {
		/** The headline, the tabs and the line under them; only the tabs where the sheet stands beside the map. */
		const val HEAD_DP = 98
		const val HEAD_ASIDE_DP = 49
		/** Of the page of a journey: its lines, and the cross. */
		const val HEAD_PAGE_DP = 45
		/** Under the handle. */
		const val HEAD_TOP_DP = 2
		const val SUMMARY_DP = 63
		const val SUMMARY_LINE_DP = 20
		/** Over it: what the ways are to keep away from. */
		const val CHIPS_DP = 44
		const val FOOT_DP = 50
		/** So little pulled up, the sheet still counts as low. */
		const val LOW_DP = 4
		/** The shadow over the buttons is there in full once the sheet is so far up. */
		const val SHADOW_DP = 24
		const val TURN_MILLIS = 150L

		/** Where OsmAnd has the head of its sheet: on it, and at the top of the screen once the sheet goes on under that. */
		val HEADS = intArrayOf(R.id.modes_layout_list_container, R.id.modes_layout_toolbar_container)
		val PAGE_PARTS = intArrayOf(R.id.modes_layout, R.id.mine_directions_foot, R.id.route_menu_cards_container)

		val TITLES = mapOf(ApplicationMode.CAR to R.string.mine_head_drive, ApplicationMode.PUBLIC_TRANSPORT to R.string.mine_head_transit,
			ApplicationMode.PEDESTRIAN to R.string.mine_head_walk, ApplicationMode.BICYCLE to R.string.mine_head_cycle)
	}
}
