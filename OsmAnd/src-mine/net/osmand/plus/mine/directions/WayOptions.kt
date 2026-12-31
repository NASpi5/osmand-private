package net.osmand.plus.mine.directions

import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.router.GeneralRouter
import net.osmand.router.GeneralRouter.RoutingParameter
import net.osmand.router.GeneralRouter.RoutingParameterType

/**
 * Something that the ways are to do or to leave out: [isOn] now. [ids]: the router's names for it. [about]: what there is to know of it before. [isHeeded]: the way that is there was looked for
 * with that in mind.
 */
class WayOption(val ids: List<String>, val title: String, val about: String?, val isOn: Boolean, val isHeeded: Boolean = true)

/** A question with a few answers, of which one counts. */
class WayQuestions(val title: String, val answers: List<WayOption>)

/**
 * What the ways by car, on foot or by bicycle are to keep away from, and what else there is to choose for them, on a page of its own as in Google Maps: only what is of use for the way of travelling that
 * is chosen. OsmAnd has it on a sheet among voices, tracks and the look of the line. It stays as it is chosen for all later trips, and the way is worked out anew once the page is closed.
 *
 * What the ways keep away from also stands on the directions themselves ([avoided]), or nobody would know why a way is so odd. A way that was found [online] may go there all the same: the service
 * there knows some of these wishes only, and goes against others where there is no other way.
 */
class WayOptions(private val activity: MapActivity, private val online: OnlineWays) {

	/** An option of the router's that has words of ours. [titleOnFoot]: where those are others. */
	private class Known(val ids: List<String>, @StringRes val title: Int, @StringRes val about: Int? = null, @StringRes val titleOnFoot: Int = title) {
		constructor(id: String, @StringRes title: Int, @StringRes about: Int? = null, @StringRes titleOnFoot: Int = title) : this(listOf(id), title, about, titleOnFoot)
	}

	/** Whose options are on the page. Null while that is closed. */
	var mode by mutableStateOf<ApplicationMode?>(null)
		private set
	var night by mutableStateOf(false)
		private set
	var questions by mutableStateOf(emptyList<WayQuestions>())
		private set
	var switches by mutableStateOf(emptyList<WayOption>())
		private set

	/** What the ways of the trip that is planned keep away from. */
	var avoided by mutableStateOf(emptyList<WayOption>())
		private set

	private val app = activity.getApp()
	private var onMore: () -> Unit = {}

	/** What was set when the page was opened. */
	private var before = emptyMap<String, Boolean>()

	/** The way that was there the last time, and what it has on it of all that can be avoided. */
	private var way: RouteCalculationResult? = null
	private var passed = emptySet<String>()

	// The page draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { WayOptionsUi(this@WayOptions) }
	}

	fun attach(parent: ViewGroup) = parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

	/** False if there is nothing to choose for this [mode] here. [onMore]: leads to all that OsmAnd has to choose. */
	fun open(mode: ApplicationMode, night: Boolean, onMore: () -> Unit): Boolean {
		val there = parametersOf(mode)
		if (switchesOf(mode, there).isEmpty()) {
			return false
		}
		this.night = night
		this.onMore = onMore
		before = there.values.associate { it.id to isOn(it, mode) }
		read(mode)
		this.mode = mode
		return true
	}

	/** However it is closed: what was tapped counts. [isLeft]: the whole screen goes, and the directions with it. */
	fun close(isLeft: Boolean = false) {
		val mode = mode ?: return
		this.mode = null
		if (parametersOf(mode).values.any { before[it.id] != isOn(it, mode) }) {
			changed(mode, isLeft)
		}
	}

	fun openMore() {
		close()
		onMore()
	}

	fun turn(option: WayOption) {
		val mode = mode ?: return
		set(option, mode, !option.isOn)
		read(mode)
	}

	fun choose(answer: WayOption, question: WayQuestions) {
		val mode = mode ?: return
		// The one without a name is that the router does not look at it at all
		val takesHeights = question.answers.any { it.ids.isEmpty() }
		question.answers.forEach { set(it, mode, it === answer || takesHeights && answer.ids.isEmpty() && it.ids == USUAL_HILLS) }
		if (takesHeights) {
			set(WayOption(listOf(GeneralRouter.USE_HEIGHT_OBSTACLES), "", null, false), mode, answer.ids.isNotEmpty())
		}
		read(mode)
	}

	/** One of [avoided] no longer is. */
	fun allow(option: WayOption) {
		val mode = app.routingHelper.appMode
		set(option, mode, false)
		changed(mode)
	}

	/** The directions are brought up to date. */
	fun follow(mode: ApplicationMode) {
		val wished = if (canChoose(mode)) parametersOf(mode).let { there -> optionsOf(AVOIDED, mode, there) + othersOf(mode, there) + optionsOf(ODD, mode, there) }.filter { it.isOn } else emptyList()
		val route = app.routingHelper.route
		if (route !== way) {
			way = route
			passed = online.passedOn(route)
		}
		val isTold = online.hasTold(route)
		val next = wished.map {
			val isHeeded = !isTold || it.ids.any { id -> online.isToldOf(id, mode) } && it.ids.none { id -> id in passed }
			if (isHeeded) it else WayOption(it.ids, it.title, it.about, it.isOn, isHeeded = false)
		}
		if (next.map { it.title to it.isHeeded } != avoided.map { it.title to it.isHeeded }) {
			avoided = next
		}
	}

	private fun changed(mode: ApplicationMode, isLeft: Boolean = false) {
		follow(mode)
		LOG.info("Directions: ways by ${mode.stringKey} avoid ${avoided.flatMap { it.ids }.joinToString("+").ifEmpty { "nothing" }}")
		app.routingHelper.onSettingsChanged(mode, true)
		if (!isLeft) {
			// The sheet has room for one line more, or one less
			activity.mapRouteInfoMenu.updateMenu()
		}
	}

	private fun read(mode: ApplicationMode) {
		val there = parametersOf(mode)
		switches = switchesOf(mode, there)
		questions = questionsOf(mode, there)
	}

	/** Along a track, and by a service that is not OsmAnd's own, there are other things to choose. */
	private fun canChoose(mode: ApplicationMode) = mode.routeService == RouteService.OSMAND && !mode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT)
			&& app.routingHelper.currentGPXRoute == null

	private fun parametersOf(mode: ApplicationMode): Map<String, RoutingParameter> {
		val router = (if (canChoose(mode)) app.getRouter(mode) else null) ?: return emptyMap()
		return RoutingHelperUtils.getParametersForDerivedProfile(mode, router).filterValues { it.type == RoutingParameterType.BOOLEAN }
	}

	private fun switchesOf(mode: ApplicationMode, there: Map<String, RoutingParameter>): List<WayOption> =
		optionsOf(AVOIDED, mode, there) + othersOf(mode, there) + optionsOf(if (mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE)) WISHED else ODD + WISHED, mode, there)

	private fun optionsOf(known: List<Known>, mode: ApplicationMode, there: Map<String, RoutingParameter>): List<WayOption> = known.mapNotNull { option ->
		val parameters = option.ids.mapNotNull { there[it] }
		if (parameters.isEmpty()) {
			return@mapNotNull null
		}
		WayOption(parameters.map { it.id }, app.getString(if (mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN)) option.titleOnFoot else option.title),
			option.about?.let { app.getString(it) }, parameters.any { isOn(it, mode) })
	}

	/** What the router can avoid besides: OsmAnd has names for it. */
	private fun othersOf(mode: ApplicationMode, there: Map<String, RoutingParameter>): List<WayOption> =
		there.values.filter { it.id.startsWith(AVOID) && it.group.isNullOrEmpty() && AVOIDED.none { known -> it.id in known.ids } }
			.map { WayOption(listOf(it.id), AndroidUtils.getRoutingStringPropertyName(app, it.id, it.name), null, isOn(it, mode)) }

	private fun questionsOf(mode: ApplicationMode, there: Map<String, RoutingParameter>): List<WayQuestions> {
		val styles = there.values.filter { it.group == STYLE }.sortedBy { !it.defaultBoolean }
			.map { WayOption(listOf(it.id), AndroidUtils.getRoutingStringPropertyName(app, it.id, it.name), null, isOn(it, mode)) }
		val heights = there[GeneralRouter.USE_HEIGHT_OBSTACLES]?.let { isOn(it, mode) }
		val hills = if (heights == null) emptyList() else HILLS.mapNotNull { (id, title) -> there[id]?.let { WayOption(listOf(id), app.getString(title), null, heights && isOn(it, mode)) } }
		return listOfNotNull(if (styles.isEmpty()) null else WayQuestions(app.getString(R.string.mine_options_style), styles),
			if (hills.isEmpty()) null else WayQuestions(app.getString(R.string.mine_options_hills), hills + WayOption(emptyList(), app.getString(R.string.mine_options_hills_any), null, heights == false)))
	}

	private fun isOn(parameter: RoutingParameter, mode: ApplicationMode): Boolean =
		if (parameter.id == GeneralRouter.USE_SHORTEST_WAY) !app.settings.FAST_ROUTE_MODE.getModeValue(mode)
		else app.settings.getCustomRoutingBooleanProperty(parameter.id, parameter.defaultBoolean).getModeValue(mode)

	private fun set(option: WayOption, mode: ApplicationMode, isOn: Boolean) {
		val there = parametersOf(mode)
		for (id in option.ids) {
			val parameter = there[id] ?: continue
			when (id) {
				GeneralRouter.USE_SHORTEST_WAY -> app.settings.FAST_ROUTE_MODE.setModeValue(mode, !isOn)
				// Not only for the one trip on which the question about them was answered
				GeneralRouter.ALLOW_PRIVATE, GeneralRouter.ALLOW_PRIVATE_FOR_TRUCK -> app.settings.FORCE_PRIVATE_ACCESS_ROUTING_ASKED.setModeValue(mode, false)
			}
			app.settings.getCustomRoutingBooleanProperty(id, parameter.defaultBoolean).setModeValue(mode, isOn)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(WayOptions::class.java)

		/** The router's names for all that it can avoid begin so. */
		const val AVOID = "avoid_"
		const val STYLE = "driving_style"

		/** What it goes by unless somebody has chosen. */
		val USUAL_HILLS = listOf("relief_smoothness_factor_plains")
		val HILLS = listOf("relief_smoothness_factor_more_plains" to R.string.mine_options_hills_least, "relief_smoothness_factor_plains" to R.string.mine_options_hills_fewer,
			"relief_smoothness_factor_hills" to R.string.mine_options_hills_more)

		/** The first ones are those that Google Maps has. */
		val AVOIDED = listOf(
			Known(GeneralRouter.AVOID_TOLL, R.string.mine_options_tolls),
			Known(GeneralRouter.AVOID_MOTORWAY, R.string.mine_options_motorways, titleOnFoot = R.string.mine_options_trunk_roads),
			Known("avoid_stairs", R.string.mine_options_stairs),
			Known(GeneralRouter.AVOID_FERRIES, R.string.mine_options_ferries),
			Known("avoid_shuttle_train", R.string.mine_options_car_trains, R.string.mine_options_car_trains_about),
			Known(GeneralRouter.AVOID_UNPAVED, R.string.mine_options_unpaved, titleOnFoot = R.string.mine_options_unpaved_paths),
			Known("avoid_footways", R.string.mine_options_footpaths),
			Known(listOf("avoid_sett", "avoid_cobblestone"), R.string.mine_options_cobbles),
			Known("avoid_tunnels", R.string.mine_options_tunnels),
			Known("avoid_fords", R.string.mine_options_fords),
			Known("avoid_ice_roads_fords", R.string.mine_options_ice_roads),
			Known("avoid_4wd_only", R.string.mine_options_rough_roads),
			Known("avoid_borders", R.string.mine_options_borders),
			Known("avoid_low_emission_zone", R.string.mine_options_zones, R.string.mine_options_zones_about)
		)

		/** What makes a way as odd as something that it avoids. */
		val ODD = listOf(
			Known(GeneralRouter.USE_SHORTEST_WAY, R.string.mine_options_shortest, R.string.mine_options_shortest_about),
			Known("prefer_unpaved", R.string.mine_options_prefer_unpaved)
		)
		val WISHED = listOf(
			Known("prefer_hiking_routes", R.string.mine_options_hiking),
			Known("prefer_tactile_paving", R.string.mine_options_tactile, R.string.mine_options_tactile_about),
			Known(listOf(GeneralRouter.ALLOW_PRIVATE, GeneralRouter.ALLOW_PRIVATE_FOR_TRUCK), R.string.mine_options_private, R.string.mine_options_private_about)
		)
	}
}
