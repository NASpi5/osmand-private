package net.osmand.plus.mine.map

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.annotation.IdRes
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.CompassVisibility
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.controls.MapHudLayout
import net.osmand.plus.views.controls.maphudbuttons.ConfigureMapButton
import net.osmand.plus.views.controls.maphudbuttons.DrawerMenuButton
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.views.controls.maphudbuttons.MyLocationButton
import net.osmand.plus.views.controls.maphudbuttons.NavigationMenuButton
import net.osmand.plus.views.controls.maphudbuttons.QuickSearchButton
import net.osmand.plus.views.controls.maphudbuttons.ZoomInButton
import net.osmand.plus.views.controls.maphudbuttons.ZoomOutButton
import net.osmand.shared.grid.ButtonPositionSize

/** Our controls on one [MapActivity]: search bar and chips on top, round buttons in OsmAnd's grid. */
class MapScreen(val activity: MapActivity, private val plugin: MapScreenPlugin) {

	private val app = activity.getApp()
	private val state = MapScreenState()
	private val hudContainer: View = activity.findViewById(R.id.map_hud_container)
	private val hud: MapHudLayout = activity.findViewById(R.id.map_hud_layout)
	private var poiFilter: PoiUIFilter? = null
	private var hudTopPadding = 0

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
		override fun handleOnBackPressed() = clearCategory()
	}

	fun attach() {
		val parent = hudContainer.parent as ViewGroup
		parent.addView(topBar, parent.indexOfChild(hudContainer) + 1, FrameLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
		hudContainer.viewTreeObserver.addOnPreDrawListener(followHud)
		activity.onBackPressedDispatcher.addCallback(activity, clearOnBack)

		layersButton.setShown(false)
		hud.addMapButton(layersButton)
		hud.addMapButton(roundButtons)
		// OsmAnd calls update() on every button of this layer as the map state changes
		activity.mapLayers.mapControlsLayer
			.addCustomMapButton(roundButtons, false, false, false, true)
		hideIdleCompass()
	}

	fun detach() {
		hudContainer.viewTreeObserver.removeOnPreDrawListener(followHud)
		clearOnBack.remove()
		if (poiFilter != null) {
			app.poiFilters.restoreSelectedPoiFilters()
			poiFilter = null
		}
	}

	fun replaces(button: MapButton): Boolean = when (button) {
		is MyLocationButton, is NavigationMenuButton -> true
		is QuickSearchButton, is DrawerMenuButton, is ConfigureMapButton,
		is ZoomInButton, is ZoomOutButton -> state.barVisible
		else -> false
	}

	private fun update(button: ComposeMapButton) {
		val active = plugin.isActive
		val visibility = activity.widgetsVisibilityHelper
		val routing = app.routingHelper
		val following = routing.isFollowingMode && !routing.isRoutePlanningMode
		val bottomShown = button.areBottomButtonsShown
		val routeDialog = button.isRouteDialogOpen

		state.night = button.isNight
		state.barVisible = active && !following && !routeDialog
				&& visibility.shouldShowTopButtons()
				&& (bottomShown || activity.contextMenu.isVisible)
				&& !activity.isTopToolbarActive
		state.chipsVisible = state.barVisible && bottomShown
		state.locationVisible = active && !routeDialog && visibility.shouldShowBackToLocationButton()
		state.directionsVisible = active && bottomShown
		state.locationKnown = app.locationProvider.lastKnownLocation != null
		state.followingLocation = app.mapViewTrackingUtilities.isMapLinkedToLocation

		// The search page can take the filter over
		if (poiFilter != null && !app.poiFilters.isPoiFilterSelected(poiFilter)) {
			poiFilter = null
			state.category = null
		}
		clearOnBack.isEnabled = state.chipsVisible && state.category != null

		button.setShown(state.locationVisible || state.directionsVisible)
		layersButton.setShown(state.chipsVisible)
		updateHudPadding()
	}

	/** Keeps OsmAnd's own widgets and buttons below the search bar. */
	private fun updateHudPadding() {
		val dp = when {
			state.chipsVisible -> BAR_HEIGHT_DP + CHIPS_HEIGHT_DP
			state.barVisible -> BAR_HEIGHT_DP
			else -> 0
		}
		val padding = AndroidUtils.dpToPx(activity, dp.toFloat())
		if (hudTopPadding != padding) {
			hudTopPadding = padding
			hud.post {
				hud.setPadding(hud.paddingLeft, hudTopPadding, hud.paddingRight, hud.paddingBottom)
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

	fun openMenu() = click(R.id.map_menu_button)

	fun goToMyLocation() = click(R.id.map_my_location_button)

	fun openDirections() = click(R.id.map_route_info_button)

	fun openSearch() {
		val filter = poiFilter
		if (filter != null) {
			clearCategory()
			activity.fragmentsHelper.showQuickSearch(filter as Any)
		} else {
			click(R.id.map_search_button)
		}
	}

	fun openLayers() {
		MapActivity.clearPrevActivityIntent()
		activity.dashboard.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP,
			AndroidUtils.getCenterViewCoordinates(layersButton))
	}

	fun toggleCategory(category: MapCategory) {
		if (state.category == category) {
			clearCategory()
			return
		}
		val type = app.poiTypes.getAnyPoiTypeByKey(category.poiKey) ?: return
		val filter = PoiUIFilter(type, app, "")
		app.poiFilters.replaceSelectedPoiFilters(filter)
		poiFilter = filter
		state.category = category
		activity.refreshMap()
	}

	fun clearCategory() {
		if (poiFilter != null) {
			poiFilter = null
			state.category = null
			clearOnBack.isEnabled = false
			app.poiFilters.restoreSelectedPoiFilters()
			activity.refreshMap()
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
	}
}
