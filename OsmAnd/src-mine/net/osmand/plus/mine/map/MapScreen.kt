package net.osmand.plus.mine.map

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.annotation.IdRes
import androidx.compose.ui.platform.ComposeView
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.navigation.NavigationPanels
import net.osmand.plus.mine.search.MapSearch
import net.osmand.plus.mine.search.SearchPage
import net.osmand.plus.mine.transit.TransitPlanner
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.CompassVisibility
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.controls.MapHudLayout
import net.osmand.plus.views.controls.maphudbuttons.ConfigureMapButton
import net.osmand.plus.views.controls.maphudbuttons.DrawerMenuButton
import net.osmand.plus.views.controls.maphudbuttons.Map3DButton
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.views.controls.maphudbuttons.MyLocationButton
import net.osmand.plus.views.controls.maphudbuttons.NavigationMenuButton
import net.osmand.plus.views.controls.maphudbuttons.QuickSearchButton
import net.osmand.plus.views.controls.maphudbuttons.ZoomInButton
import net.osmand.plus.views.controls.maphudbuttons.ZoomOutButton
import net.osmand.shared.grid.ButtonPositionSize
import kotlin.math.abs

/** Our controls on one [MapActivity]: search, chips, round buttons in OsmAnd's grid, navigation panels. */
class MapScreen(val activity: MapActivity, private val plugin: MapScreenPlugin) {

	private val app = activity.getApp()
	private val state = MapScreenState()
	private val hudContainer: View = activity.findViewById(R.id.map_hud_container)
	private val hud: MapHudLayout = activity.findViewById(R.id.map_hud_layout)
	private val mapSearch = MapSearch(activity, plugin.searchPins, state)
	private val searchPage = SearchPage(activity, mapSearch)
	private val navigation = NavigationPanels(activity)
	private val layersSheet = LayersSheet(activity, ::openConfigureMap)
	private val areasSheet = AreasSheet(activity)
	private val menuCard = MenuCard(activity, { areasSheet.open(state.night) }) { click(R.id.map_menu_button) }
	private val transit = TransitPlanner(activity, plugin.transitLayer)
	private val phoneTurn = PhoneTurn(activity)
	private var hudTopPadding = 0
	private var hudBottomPadding = 0

	// The scale on the new engine's map, see placeScale
	private var scaleZoom = Double.NaN
	private var scaleUntil = 0L
	private var scaleShown = true
	private val scaleOver = Runnable { placeScale() }

	/** True while our panels show the route and OsmAnd's widgets stay away. */
	val isNavigating: Boolean get() = navigation.state.shown

	private val topBar = ComposeView(activity).apply {
		setContent { MapTopBar(state, this@MapScreen) }
	}
	private val layersButton = ComposeMapButton(activity, ::layersPosition) {
		MapLayersButton(state, this@MapScreen)
	}
	private val roundButtons = ComposeMapButton(activity, ::roundButtonsPosition, ::update) {
		MapRoundButtons(state, this@MapScreen)
	}

	// OsmAnd fades the whole HUD out when the map is tapped; the top bar sits beside it, so copy that
	private val followHud = ViewTreeObserver.OnPreDrawListener {
		val visibility = if (hudContainer.visibility == View.VISIBLE) View.VISIBLE else View.INVISIBLE
		if (topBar.visibility != visibility) {
			topBar.visibility = visibility
		}
		if (topBar.alpha != hudContainer.alpha) {
			topBar.alpha = hudContainer.alpha
		}
		true
	}

	private val clearOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = clearSearch()
	}

	fun attach() {
		val parent = hudContainer.parent as ViewGroup
		val index = parent.indexOfChild(hudContainer) + 1
		parent.addView(topBar, index, FrameLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
		navigation.attach(parent, index + 1)
		layersSheet.attach(parent)
		areasSheet.attach(parent)
		menuCard.attach(parent)
		hudContainer.viewTreeObserver.addOnPreDrawListener(followHud)
		activity.onBackPressedDispatcher.addCallback(activity, clearOnBack)
		mapSearch.covered = { if (topBar.visibility == View.VISIBLE) topBar.height else 0 }
		mapSearch.attach()
		searchPage.attach()
		phoneTurn.attach()

		layersButton.setShown(false)
		hud.addMapButton(layersButton)
		hud.addMapButton(roundButtons)
		// OsmAnd calls update() on every button of this layer as the map state changes
		activity.mapLayers.mapControlsLayer
			.addCustomMapButton(roundButtons, false, false, false, true)
		hideIdleCompass()
	}

	fun detach() {
		phoneTurn.detach()
		transit.detach()
		areasSheet.detach()
		hudContainer.viewTreeObserver.removeOnPreDrawListener(followHud)
		hudContainer.removeCallbacks(scaleOver)
		clearOnBack.remove()
		searchPage.detach()
		mapSearch.detach()
	}

	fun transitCard(night: Boolean): BaseCard? = transit.card(night)

	fun transitRect(): QuadRect? = transit.rect()

	fun showTransitOnMap(): Boolean = transit.showOnMap()

	fun replaces(button: MapButton): Boolean = when (button) {
		is MyLocationButton, is NavigationMenuButton, is Map3DButton -> true
		is QuickSearchButton, is DrawerMenuButton, is ConfigureMapButton,
		is ZoomInButton, is ZoomOutButton -> state.barVisible || isNavigating
		else -> false
	}

	private fun update(button: ComposeMapButton) {
		val active = plugin.isActive
		val visibility = activity.widgetsVisibilityHelper
		val routing = app.routingHelper
		val following = routing.isFollowingMode && !routing.isRoutePlanningMode
		val bottomShown = button.areBottomButtonsShown
		val routeDialog = button.isRouteDialogOpen

		showNavigation(active && following && !routeDialog, button.isNight)
		transit.followMenu()
		// A place opened on a bare map (a tap on an empty spot had cleared the bars away, MapScreenPlugin)
		// brings the bars back with its sheet, as in Google Maps. OsmAnd left them away until the next tap
		if (active && activity.contextMenu.isVisible && hudContainer.visibility != View.VISIBLE) {
			activity.showMapControls()
		}

		state.night = button.isNight
		state.barVisible = active && !following && !routeDialog
				&& visibility.shouldShowTopButtons()
				&& (bottomShown || activity.contextMenu.isVisible)
				&& !activity.isTopToolbarActive
		state.layersVisible = state.barVisible && bottomShown
		state.chipsVisible = state.layersVisible && mapSearch.query == null
		state.locationVisible = active && !routeDialog && visibility.shouldShowBackToLocationButton()
		state.directionsVisible = active && bottomShown && !following
		state.locationKnown = app.locationProvider.lastKnownLocation != null
		state.followingLocation = app.mapViewTrackingUtilities.isMapLinkedToLocation
		// The map turns with the phone only while it is at the location, and not on a route
		if (routing.isFollowingMode || routing.isRoutePlanningMode) {
			phoneTurn.onRoute()
		} else if (!state.followingLocation) {
			phoneTurn.onAway()
		}
		state.turnsWithPhone = state.followingLocation && !routing.isFollowingMode && phoneTurn.isOn

		clearOnBack.isEnabled = state.layersVisible && state.searchTitle != null

		button.setShown(state.locationVisible || state.directionsVisible)
		layersButton.setShown(state.layersVisible)
		updateHudPadding()

		val zoom = activity.mapView.currentRotatedTileBox.fullZoom
		if (!scaleZoom.isNaN() && abs(zoom - scaleZoom) > SCALE_ZOOM_STEP) {
			scaleUntil = SystemClock.uptimeMillis() + SCALE_MILLIS
			hudContainer.removeCallbacks(scaleOver)
			hudContainer.postDelayed(scaleOver, SCALE_MILLIS + 50)
		}
		scaleZoom = zoom
		placeScale()
	}

	/**
	 * OsmAnd's scale, at the bottom of the map. On the new engine's map the line of credits lies there, and
	 * the scale is as in Google Maps: above that line, and to be seen while the map is zoomed and a moment
	 * after. It fades to next to nothing and stays where it is: what reads the screen (a screen reader, the
	 * tests) passes over a view that has no alpha at all.
	 */
	private fun placeScale() {
		val scale = activity.findViewById<View>(R.id.map_ruler_layout) ?: return
		val engine = MapEngine.current
		val shift = when {
			isNavigating -> WIDGETS_AWAY_PX
			engine != null -> -engine.creditsHeight.toFloat()
			else -> 0f
		}
		if (scale.translationY != shift) {
			scale.translationY = shift
		}
		val shown = engine == null || SystemClock.uptimeMillis() < scaleUntil
		if (shown != scaleShown) {
			scaleShown = shown
			scale.animate().cancel()
			if (shown) {
				scale.alpha = 1f
			} else {
				scale.animate().alpha(SCALE_FAINT).setDuration(SCALE_FADE_MILLIS).start()
			}
		}
	}

	private fun showNavigation(shown: Boolean, night: Boolean) {
		if (isNavigating != shown) {
			// Out of the screen rather than hidden: OsmAnd shows and hides these itself
			val shift = if (shown) WIDGETS_AWAY_PX else 0f
			WIDGET_PANELS.forEach { activity.findViewById<View>(it)?.translationY = shift }
		}
		navigation.show(shown, night)
	}

	/** Keeps OsmAnd's own widgets and buttons clear of our bars. */
	private fun updateHudPadding() {
		val topDp = when {
			isNavigating -> TURN_PANEL_DP
			state.chipsVisible -> BAR_HEIGHT_DP + CHIPS_HEIGHT_DP
			state.barVisible -> BAR_HEIGHT_DP
			else -> 0
		}
		val top = AndroidUtils.dpToPx(activity, topDp.toFloat())
		val bottom = if (isNavigating) AndroidUtils.dpToPx(activity, TRIP_PANEL_DP.toFloat()) else 0
		if (hudTopPadding != top || hudBottomPadding != bottom) {
			hudTopPadding = top
			hudBottomPadding = bottom
			hud.post {
				hud.setPadding(hud.paddingLeft, hudTopPadding, hud.paddingRight, hudBottomPadding)
				hud.updateButtons()
			}
		}
	}

	private fun roundButtonsPosition(): ButtonPositionSize {
		val both = state.locationVisible && state.directionsVisible
		return ButtonPositionSize("mine_round_buttons", 10, ButtonPositionSize.POS_RIGHT, ButtonPositionSize.POS_BOTTOM)
			.setSize(10, if (both) 19 else 10)
			.setMoveVertical()
	}

	private fun layersPosition(): ButtonPositionSize =
		ButtonPositionSize("mine_layers", 8, ButtonPositionSize.POS_RIGHT, ButtonPositionSize.POS_TOP)
			.setMoveVertical()

	/** OsmAnd's own button does the work, so its rules (permissions, modes) stay in one place. */
	private fun click(@IdRes id: Int) {
		activity.findViewById<View>(id)?.callOnClick()
	}

	fun openMenu() = menuCard.open(state.night)

	/**
	 * The location button. On a map that is at the location already it turns the map with the phone, and at the
	 * next tap north up again, as in Google Maps ([PhoneTurn]); OsmAnd's button does nothing there. Not on a
	 * route, and not while the map is still on its way to the location.
	 */
	fun goToMyLocation() {
		val tracking = app.mapViewTrackingUtilities
		val routing = app.routingHelper
		if (plugin.isActive && app.locationProvider.lastKnownLocation != null && tracking.isMapLinkedToLocation
			&& !tracking.isMovingToMyLocation && !routing.isFollowingMode && !routing.isRoutePlanningMode) {
			phoneTurn.toggle()
			activity.refreshMap()
		} else {
			click(R.id.map_my_location_button)
		}
	}

	fun openDirections() = click(R.id.map_route_info_button)

	fun openSearch() = searchPage.open(state.searchTitle.orEmpty(), state.night)

	fun searchArea() = mapSearch.searchArea()

	fun clearSearch() {
		clearOnBack.isEnabled = false
		mapSearch.clear()
	}

	fun openLayers() = layersSheet.open(state.night)

	private fun openConfigureMap() {
		MapActivity.clearPrevActivityIntent()
		activity.dashboard.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP,
			AndroidUtils.getCenterViewCoordinates(layersButton))
	}

	fun toggleCategory(category: MapCategory) {
		if (state.category == category) {
			clearSearch()
		} else {
			mapSearch.showCategory(category)
		}
	}

	/** Like Google Maps: no compass while north is up, unless the profile says otherwise. */
	private fun hideIdleCompass() {
		val preference = app.mapButtonsHelper.compassButtonState.visibilityPref
		for (mode in ApplicationMode.allPossibleValues()) {
			if (!preference.isSetForMode(mode)) {
				preference.setModeValue(mode, CompassVisibility.VISIBLE_IF_MAP_ROTATED)
			}
		}
	}

	private companion object {
		const val BAR_HEIGHT_DP = 72
		const val CHIPS_HEIGHT_DP = 44
		const val TURN_PANEL_DP = 112
		const val TRIP_PANEL_DP = 84
		const val WIDGETS_AWAY_PX = -20000f
		/** The scale shows on the new engine's map once it is zoomed by this much, and for so long after. */
		const val SCALE_ZOOM_STEP = 0.01
		const val SCALE_MILLIS = 1500L
		const val SCALE_FADE_MILLIS = 300L
		const val SCALE_FAINT = 0.01f
		// The scale bar too: it showed through behind the speed, and Google Maps has none on the road
		val WIDGET_PANELS = listOf(R.id.top_widgets_panel, R.id.map_left_widgets_panel,
			R.id.map_right_widgets_panel, R.id.map_bottom_widgets_panel, R.id.lanes_widget_special_position,
			R.id.map_ruler_layout)
	}
}
