package net.osmand.plus.mine.map

import android.Manifest
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.annotation.IdRes
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityCompat
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.QuadRect
import net.osmand.data.SpecialPointType
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.dialogs.DirectionsDialogs
import net.osmand.plus.dialogs.selectlocation.SelectLocationController
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mapcontextmenu.other.DestinationReachedFragment
import net.osmand.plus.measurementtool.MeasurementToolFragment
import net.osmand.plus.mine.directions.AskedStop
import net.osmand.plus.mine.directions.AskedWay
import net.osmand.plus.mine.directions.DirectionsSheet
import net.osmand.plus.mine.directions.MapFit
import net.osmand.plus.mine.directions.ModeTabs
import net.osmand.plus.mine.directions.ModeTimes
import net.osmand.plus.mine.directions.QuickStart
import net.osmand.plus.mine.directions.RouteButtons
import net.osmand.plus.mine.directions.RouteList
import net.osmand.plus.mine.directions.TimeWindow
import net.osmand.plus.mine.directions.RoutePoints
import net.osmand.plus.mine.directions.RouteStops
import net.osmand.plus.mine.directions.RouteTaps
import net.osmand.plus.mine.directions.StepPage
import net.osmand.plus.mine.directions.TripMenu
import net.osmand.plus.mine.directions.WayOptions
import net.osmand.plus.mine.engine.EngineOverlays
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.location.LocationNotice
import net.osmand.plus.mine.measure.MeasurePage
import net.osmand.plus.mine.measure.Measured
import net.osmand.plus.mine.navigation.Arrival
import net.osmand.plus.mine.navigation.NavigationPanels
import net.osmand.plus.mine.navigation.OldTrip
import net.osmand.plus.mine.parking.ParkingNotice
import net.osmand.plus.mine.parking.ParkingSpot
import net.osmand.plus.mine.place.LinkedEnd
import net.osmand.plus.mine.place.PlaceTime
import net.osmand.plus.mine.place.SheetRise
import net.osmand.plus.mine.place.WayLink
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.mine.privacy.DoorHelp
import net.osmand.plus.mine.privacy.DoorNotice
import net.osmand.plus.mine.search.FoundList
import net.osmand.plus.mine.search.KindIcons
import net.osmand.plus.mine.search.Drive
import net.osmand.plus.mine.search.KindSearch
import net.osmand.plus.mine.search.KindsSheet
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.mine.search.MapSearch
import net.osmand.plus.mine.search.PlaceKinds
import net.osmand.plus.mine.search.SearchPage
import net.osmand.plus.mine.search.Shortcut
import net.osmand.plus.mine.search.ShortcutDrives
import net.osmand.plus.mine.search.TilePlaces
import net.osmand.plus.mine.search.VoiceSearch
import net.osmand.plus.mine.search.shownName
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.mine.saved.ListSheet
import net.osmand.plus.mine.saved.RemovedPlace
import net.osmand.plus.mine.saved.SaveSheet
import net.osmand.plus.mine.saved.SavedPage
import net.osmand.plus.mine.saved.SavedPlaces
import net.osmand.plus.mine.search.NoSpot
import net.osmand.plus.mine.settings.SettingsPage
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.transit.FollowSheet
import net.osmand.plus.mine.transit.TflLines
import net.osmand.plus.mine.transit.TransitLine
import net.osmand.plus.mine.transit.TransitPage
import net.osmand.plus.mine.transit.TransitPlanner
import net.osmand.plus.mine.transit.TransitSheet
import net.osmand.plus.myplaces.favorites.FavoritesListener
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.controllers.CompassModeWidgetDialogController
import net.osmand.plus.settings.enums.CompassVisibility
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.controls.MapHudLayout
import net.osmand.plus.views.controls.maphudbuttons.CompassButton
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
import net.osmand.util.MapUtils
import java.util.function.Consumer
import kotlin.concurrent.thread
import kotlin.math.abs

/** Our controls on one [MapActivity]: search, chips, round buttons in OsmAnd's grid, navigation panels. */
class MapScreen(val activity: MapActivity, private val plugin: MapScreenPlugin) {

	private val app = activity.getApp()
	private val state = MapScreenState()
	private val hudContainer: View = activity.findViewById(R.id.map_hud_container)
	private val hud: MapHudLayout = activity.findViewById(R.id.map_hud_layout)
	private val lastFix = LastFix(app)
	private val foundList = FoundList(activity, plugin.searchPins, lastFix, plugin.wikipedia, ::openFound, ::findWayTo,
		{ addStop(it.location, describe(it)) }, ::clearSearch)
	private val placeKinds = PlaceKinds({ app.resources.openRawResource(R.raw.mine_kinds) }, { app.resources.openRawResource(R.raw.mine_things) })
		.also { thread(name = "Kinds of places", block = it::prepare) }
	private val tilePlaces = TilePlaces(app, plugin.onlineSources.cover)
	private val mapSearch = MapSearch(activity, plugin.searchPins, foundList, placeKinds, plugin.knownMaps, tilePlaces, lastFix, state)
	private val kindsSheet = KindsSheet(activity, placeKinds, KindIcons(app)) { mapSearch.show(KindSearch(it, it.title)) }
	private val sheetRise = SheetRise(activity, plugin.wikipedia, ::isMoreToCome)
	private val lines = TflLines { app.resources.openRawResource(R.raw.mine_lines).bufferedReader() }
	private val quickStart = QuickStart(activity)
	private val searchPage = SearchPage(activity, mapSearch, placeKinds, plugin.knownMaps, plugin.onlineSources, tilePlaces, lastFix, sheetRise,
		ShortcutDrives(app, plugin.trafficTimes), lines, plugin.transitSources, quickStart, ::findWay, ::showLine)
	private val navigation = NavigationPanels(activity, plugin.trafficTimes, plugin.tripTraffic, plugin.tripVoice, ::openRouteSearch, ::openLayers)
	private val arrival = Arrival(activity, plugin.tripLog, ::findCarParks, ::openCar)
	private val layersSheet = LayersSheet(activity, plugin.tomtom, ::openConfigureMap)
	private val areasSheet = AreasSheet(activity)
	private val savedPlaces = SavedPlaces(app)
	private val saveSheet = SaveSheet(activity, savedPlaces, ::offerBack)
	private val savedPage = SavedPage(activity, savedPlaces, saveSheet, lastFix, placeKinds, { list, removed ->
		openList(list.id, state.night, null)
		listSheet.edits.takeOver(removed)
	}) { point -> searchPage.open("", state.night, point) }
	private val listSheet = ListSheet(activity, savedPlaces, saveSheet, lastFix, plugin.wikipedia, { if (state.barVisible) state.barFoot else 0 }, ::openSaved, ::openLists)

	/** The place whose sheet has led to the open list of saved ones. Null where that was the page of all lists. */
	private var listOpener: ListOpener? = null
	private val settingsPage = SettingsPage(activity, tilePlaces)
	internal val measurePage = MeasurePage(activity, ::leaveMeasuring)

	/** The place that somebody measures from: its sheet is there again afterwards. */
	private var measuredFrom: OpenPlace? = null
	private val menuCard = MenuCard(activity, { areasSheet.open(state.night) }, ::openLists,
		{ settingsPage.open(state.night) }) {
		click(R.id.map_menu_button)
	}
	private val mapFit = MapFit(activity)
	private val timeWindow = TimeWindow(activity, plugin.askedTime, plugin.timeWindow)
	private val transit = TransitPlanner(activity, plugin.transitSources, plugin.transitLayer, plugin.journeyTrip, plugin.askedTime, timeWindow, lastFix,
		plugin.onlineSources.cover, mapFit) {
		choosePoint(PointType.START)
	}
	private val transitSheet = TransitSheet(activity, plugin.transitSources, lines, plugin.transitLayer, mapFit, transit,
		{ if (isNavigating) navigation.covered else 0 }) { plugin.journeyTrip.isOn }
	private val followSheet = FollowSheet(activity, plugin.journeyTrip, plugin.transitSources, plugin.transitLayer, lastFix,
		{ if (state.barVisible) state.barFoot else 0 }) { openTransit(it, state.night) }
	private val wayOptions = WayOptions(activity, plugin.onlineWays)
	private val routeList = RouteList(activity, plugin.otherRoutes, plugin.onlineWays, plugin.tomtom, plugin.plannedTimes, plugin.askedTime, wayOptions, mapFit,
		{ choosePoint(PointType.START) }, ::askTrafficKey)
	private val modeTabs = ModeTabs(app, ModeTimes(app, plugin.trafficTimes, plugin.plannedTimes, plugin.onlineWays), transit, plugin.askedTime)
	private val directions = DirectionsSheet(activity, modeTabs, routeList, mapFit, transit, timeWindow, wayOptions, ::leaveDirections)
	private val warmUpDirections = Runnable { directions.warmUp() }
	private val readKnownPlaces = Runnable { plugin.knownMaps.prepare(lastFix.origin()) }
	private val routeStops = RouteStops(activity)
	private val routePoints = RoutePoints(activity, routeStops)
	private val routeButtons = RouteButtons(activity, routePoints, state, ::openLayers, routeList::addStop, ::turnNorth, ::lookAtMyLocation)
	private val stepPage = StepPage(activity, routeList, plugin.otherRoutes, routePoints, mapFit, state, ::lookAtMyLocation)
	private val locationNotice = LocationNotice(activity)
	private val ownWay = plugin.ownWay
	private val doorNotice = DoorNotice(app, DoorHelp(activity), state) { searchPage.state.open || settingsPage.state.open || savedPage.state.open }

	/** One sheet of OsmAnd's becomes the next. */
	val sheetSwap = SheetSwap(activity, ::edgeOfOurs)

	private val phoneTurn = PhoneTurn(activity)
	private val tidyMap = TidyMap(activity, sheetRise, directions::lower)
	private val placeTime = PlaceTime(activity, plugin.trafficTimes)
	private val onTraffic = TrafficTimes.Listener { route ->
		directions.tabs.trafficChanged(route)
		placeTime.trafficChanged(route)
		searchPage.drives.trafficChanged(route)
		ownWay.trafficChanged(route)
	}
	private var hudTopPadding = 0
	private var hudBottomPadding = 0

	private val scale = MapScale(activity, plugin.scaleWish)

	private var layersKnownUntil = 0L
	private var isCompassLeaving = false
	private val compassOver = Runnable {
		state.compassVisible = false
		layersButton.setShown(state.layersVisible)
	}

	// The round buttons on a place's sheet, see rideOnSheet
	private val spot = IntArray(2)
	private var rideShift = 0f
	private var rideGlides = false
	private var sheetHeight = 0

	/** Where the sheet begins that has the foot of the map, in pixels from the top. */
	private var sheetEdge = Int.MAX_VALUE
	private var buttonsFoot: Int? = null

	/** What the open sheet is of. */
	private var openPlace: Any? = null

	/** What stands beside its pin on the map. */
	private var nameByPin: String? = null
	private var isPlaceOpen = false

	private val takeLinkedWay = Runnable { openLinkedWay() }

	/** How often a link has waited for a trip to come back. */
	private var tripLooks = 0

	/** True while our panels show the route and OsmAnd's widgets stay away. */
	val isNavigating: Boolean get() = navigation.state.shown

	/** Those widgets are out of the screen: on a trip, and as long as the page at its end is there. */
	private var areWidgetsAway = false

	/** As of the last round: what follows the end of it is up to the next. */
	private var isMeasuring = false

	/** The microphone of the search bar. */
	val voice: VoiceSearch get() = searchPage.voice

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
		foundList.fade(hudContainer.alpha, visibility != View.VISIBLE)
		followSheet.fade(hudContainer.alpha, visibility != View.VISIBLE)
		listSheet.fade(hudContainer.alpha, visibility != View.VISIBLE)
		followOnBack.isEnabled = followSheet.isRaised
		tripOnBack.isEnabled = navigation.hasBack || arrival.isShown
		measurePage.follow(state.night)
		rideOnSheet()
		// On its side the phone can have its camera there, and the buttons keep clear of that
		scale.follow(mapFoot(), (hud.right - hudContainer.width - stepPage.aside).toFloat(), if (visibility == View.VISIBLE) hudContainer.alpha else 0f)
		namePlace()
		transitSheet.follow(state.night)
		directions.follow()
		stepPage.follow(state.night)
		routePoints.follow()
		routeButtons.follow()
		tidyMap.onFrame()
		true
	}

	private val clearOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() {
			if (!foundList.stepDown()) {
				clearSearch()
			}
		}
	}

	// The directions sheet is away and the whole map shows the route, see showWholeRoute. The sheet goes a
	// moment after it was told to
	private var wholeRoute = false
	private var sheetGone = false

	/** What a finger does on the map of the directions. */
	val routeTaps = RouteTaps(activity, object : RouteTaps.Screen {
		override val hasDirections: Boolean get() = wholeRoute || activity.mapRouteInfoMenu.isVisible
		override val isCovered: Boolean get() = transitSheet.isOpen || stepPage.isOpen
		override val hasLine: Boolean get() = transitSheet.isOverMap
		override val isPlanning: Boolean get() = tidyMap.isPlanning && activity.pointToNavigate != null
		override fun openBeside(open: () -> Boolean): Boolean = tidyMap.openBeside(open)
		override fun onNothing() {
			if (hasLine) {
				transitSheet.sheet.moveTo(SheetHeight.LOW)
			} else if (!stepPage.isOpen && !showRouteSheet() && !showWholeRoute()) {
				activity.mapRouteInfoMenu.hide()
			}
		}
	})

	private val sheetOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() {
			showRouteSheet()
		}
	}

	// The page of a journey by public transport is there in place of the list of them
	private val pageOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = transit.closePage()
	}

	// The page of the journey that somebody is on is up, over what there is to do next
	private val followOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = followSheet.makeRoom()
	}

	// A trip is about to begin, and there is nothing but the map that Back could close
	private val startOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = callOffStart()
	}

	private val listOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() {
			if (!listSheet.stepDown()) {
				leaveList()
			}
		}
	}

	// On a trip there is something over the map, or on it, that goes before the trip does; at its end it is the page about it
	private val tripOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = if (arrival.isShown) arrival.close() else navigation.back()
	}

	private val measureOnBack = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = leaveMeasuring()
	}

	/** Somebody is on a journey of the directions from now on. */
	private fun onSetOff() {
		leaveWholeRoute()
		tidyMap.setOff()
		mapSearch.clear()
	}

	private fun onJourneyPage(isOpen: Boolean) {
		routePoints.isAway = isOpen
		pageOnBack.isEnabled = isOpen
		directions.showPage(isOpen)
	}

	fun attach() {
		val parent = hudContainer.parent as ViewGroup
		scale.attach(parent, parent.indexOfChild(hudContainer))
		val index = parent.indexOfChild(hudContainer) + 1
		followSheet.attach(parent, index)
		foundList.attach(parent, index + 1)
		listSheet.attach(parent, index + 2)
		parent.addView(topBar, index + 3, FrameLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
		navigation.attach(parent, index + 4)
		arrival.attach(parent, index + 6)
		routeButtons.attach()
		routePoints.attach()
		layersSheet.attach(parent)
		kindsSheet.attach(parent)
		areasSheet.attach(parent)
		menuCard.attach(parent)
		savedPage.attach(parent)
		saveSheet.attach(parent)
		settingsPage.attach(parent)
		transit.options.attach(parent)
		wayOptions.attach(parent)
		timeWindow.attach(parent)
		transitSheet.attach()
		hudContainer.viewTreeObserver.addOnPreDrawListener(followHud)
		// The last one is asked first: the page of a journey closes before the directions are left
		tidyMap.attach()
		if (app.routingHelper.isRouteWasFinished && DestinationReachedFragment.wasShown()) {
			// The phone was turned while the page about the trip was there
			arrival.show(state.night)
		}
		activity.onBackPressedDispatcher.addCallback(activity, followOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, startOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, listOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, tripOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, clearOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, pageOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, sheetOnBack)
		activity.onBackPressedDispatcher.addCallback(activity, measureOnBack)
		transit.onPage = ::onJourneyPage
		transit.onRun = { openTransit(it, transit.state.night) }
		transit.onSetOff = ::onSetOff
		transitSheet.onSearchAgain = { searchPage.reopen(state.night) }
		routePoints.edgeOver = transitSheet::edge
		routePoints.choices = TripMenu(app, directions, routeStops)::choices
		routeStops.onChoose = { point, slot -> if (slot == null) choosePoint(point) else searchPage.openFor(slot, state.night) }
		routeStops.onOpen = { isOpen ->
			if (isOpen) {
				directions.lower()
			}
			// The card takes more of the map than before, or less again
			routeList.wantsFit = true
		}
		searchPage.onStop = routeStops::put
		routeList.onStep = stepPage::open
		mapSearch.covered = {
			// Not what comes and goes under the chips, like the word that a search is under way
			if (isNavigating) navigation.covered else if (state.barVisible) state.barFoot else 0
		}
		lastFix.attach()
		mapSearch.attach()
		// Also a place that was found takes the map from the list
		mapSearch.onChange = ::closeList
		mapSearch.isUnderList = listSheet::isOpen
		searchPage.attach()
		plugin.trafficTimes.addListener(onTraffic)
		// The file has them at once, the maps after some seconds, which may as well begin when the first picture is there
		plugin.knownMaps.prepare(lastFix.origin(), isJustKept = true)
		hudContainer.postDelayed(readKnownPlaces, KNOWN_PLACES_MILLIS)
		phoneTurn.attach()
		mapFit.attach()
		doorNotice.attach()

		layersButton.setShown(false)
		hud.addMapButton(layersButton)
		hud.addMapButton(roundButtons)
		// OsmAnd calls update() on every button of this layer as the map state changes
		activity.mapLayers.mapControlsLayer
			.addCustomMapButton(roundButtons, false, false, false, true)
		hideIdleCompass()
		plugin.keptStart?.let(quickStart::restore)
		plugin.keptStart = null
		// The one under the other
		plugin.keptLine?.let { transitSheet.restore(it, app.daynightHelper.isNightMode(ThemeUsageContext.MAP)) }
		plugin.keptLine = null
		plugin.keptList?.let {
			if (listSheet.restore(it, app.daynightHelper.isNightMode(ThemeUsageContext.MAP))) {
				listOpener = plugin.keptOpener
			}
		}
		plugin.keptList = null
		plugin.keptOpener = null
		plugin.keptSearch?.let(searchPage::restore)
		plugin.keptSearch = null
		plugin.keptRemoved?.let(::offerBack)
		plugin.keptRemoved = null
		plugin.keptMeasure?.let { (way, from) ->
			measuredFrom = from
			measurePage.open(way, app.daynightHelper.isNightMode(ThemeUsageContext.MAP))
		}
		plugin.keptMeasure = null
		plugin.keptStep?.let(stepPage::restore)
		plugin.keptStep = null
	}

	/** The app is on the screen again: what goes by where the phone is and by the traffic may not hold any more. */
	fun onResume() {
		if (ParkingNotice.takeTap(activity.intent)) {
			plugin.isCarAsked = true
		}
		if (plugin.isCarAsked) {
			withSaved {
				// It may have waited for a while: the map can be away again by now, and another one can wait beside this
				if (plugin.isCarAsked && app.settings.MAP_ACTIVITY_ENABLED) {
					plugin.isCarAsked = false
					showCar()
				}
			}
		}
		if (plugin.oldTrip.isNewToMap) {
			plugin.oldTrip.isNewToMap = false
			// By the launcher's shortcut for home, or with the button of its notification: as if it had begun here (MapActions.startNavigation), once OsmAnd lets the map move again
			hudContainer.post {
				if (app.routingHelper.isFollowingMode) {
					LOG.info("Map screen: goes to the location, for a trip that is on since the map was away")
					app.mapViewTrackingUtilities.backToLocationImpl(TRIP_ZOOM, true)
				}
			}
		}
		doorNotice.onResume()
		ownWay.renew()
		quickStart.onResume()
		placeTime.update()
		searchPage.onResume()
		listSheet.renew()
		plugin.linkedTrack.attach(activity)
		openLinkedWay()
	}

	fun detach() {
		if (activity.isChangingConfigurations) {
			plugin.keptSearch = searchPage.keep()
			plugin.keptLine = transitSheet.keep()
			plugin.keptList = listSheet.keep()
			plugin.keptOpener = listOpener
			plugin.keptStart = quickStart.keep()
			plugin.keptMeasure = if (measurePage.isOpen) measurePage.state.way to measuredFrom else null
			plugin.keptStep = stepPage.keep()
			// What was removed on the page of the saved places is the later one
			plugin.keptRemoved = savedPage.edits.removed?.takeIf { savedPage.state.open } ?: offered?.takeIf { (notice, _) -> notice === state.notice }?.second
		} else {
			timeWindow.close()
		}
		// What was tapped counts, also when the phone is turned before the page is closed
		wayOptions.close(isLeft = true)
		// The questions for a key go with the screen
		plugin.tomtom.endTrial()
		plugin.transitSources.rail.endTrial()
		plugin.linkedTrack.detach()
		hudContainer.removeCallbacks(takeLinkedWay)
		// It would stay beside the next pin without a name: the map knows it longer than this screen lives
		MapEngine.namePin(null)
		doorNotice.detach()
		phoneTurn.detach()
		mapFit.detach()
		plugin.trafficTimes.removeListener(onTraffic)
		placeTime.stop()
		quickStart.giveUp()
		transitSheet.detach()
		transit.detach()
		hudContainer.removeCallbacks(warmUpDirections)
		hudContainer.removeCallbacks(readKnownPlaces)
		directions.tabs.stop()
		routeList.detach()
		routePoints.detach()
		areasSheet.detach()
		hudContainer.viewTreeObserver.removeOnPreDrawListener(followHud)
		hudContainer.removeCallbacks(compassOver)
		scale.detach()
		ownWay.rest()
		measurePage.detach()
		stepPage.detach()
		followSheet.detach()
		navigation.detach()
		followOnBack.remove()
		startOnBack.remove()
		listOnBack.remove()
		tripOnBack.remove()
		clearOnBack.remove()
		pageOnBack.remove()
		sheetOnBack.remove()
		measureOnBack.remove()
		tidyMap.detach()
		searchPage.detach()
		mapSearch.detach()
		foundList.detach()
		listSheet.detach()
		lastFix.detach()
	}

	fun routeCard(night: Boolean): BaseCard? = routeList.card(night)

	/** What the directions sheet fits into the map above it, where OsmAnd has the route alone. */
	fun routeRect(route: QuadRect): QuadRect = routeList.rect(route)

	/** What it fits in instead, just now: see [MapFit.look]. */
	val directionsPart: QuadRect? get() = mapFit.part

	fun routesChanged() = routeList.refresh()

	fun mapsChanged() = routeList.mapsCame()

	/** How long it takes to the place whose sheet is open, after how far it is. */
	fun showPlaceTime(sheet: View, menu: MapContextMenu, night: Boolean) {
		placeTime.show(sheet, menu, night)
		// What often follows is the directions there. Not while this sheet is on its way
		hudContainer.removeCallbacks(warmUpDirections)
		hudContainer.postDelayed(warmUpDirections, WARM_UP_MILLIS)
	}

	/** Called each time OsmAnd has filled in its directions sheet, and once it has chosen the cards for it. */
	fun showDirections(sheet: View, night: Boolean, onChoose: Consumer<ApplicationMode>) {
		directions.show(sheet, night, onChoose)
		routePoints.show(sheet, night)
	}

	fun showCards(cards: List<BaseCard>) = directions.showCards(cards)

	/** Whether the map shows [part] of it already, where OsmAnd is about to fit it in above the directions. While they are covered it is not for them. */
	fun isFitted(part: QuadRect, width: Int, height: Int, top: Int): Boolean = transitSheet.isOpen || mapFit.isShown(part, width, height, top)

	/**
	 * How far down the screen the card with the start and the destination reaches, and the head of a pin below
	 * it: the route is fitted in from there on. 0 without the card.
	 */
	val directionsTop: Int
		get() = routePoints.covered.let { if (it > 0) it + AndroidUtils.dpToPx(activity, PIN_ROOM_DP) else 0 }

	/** Where a bus or a train goes, or all that leaves a stop: over the sheet that is there. */
	fun openTransit(page: TransitPage, night: Boolean) = transitSheet.open(page, night)

	fun openLine(id: String, around: LatLon, night: Boolean): Boolean = transitSheet.openLine(id, around, night)

	/** A line of public transport that was looked for, or null for all of them. */
	private fun showLine(line: TransitLine?) {
		activity.contextMenu.close()
		transitSheet.search(line, lastFix.origin(), state.night)
	}

	/** All lists of saved places, on a page of their own. */
	private fun openLists() {
		closeList()
		savedPage.open(state.night)
	}

	/** One of them, from the sheet of a place in it: that is there again when the list is left. */
	fun openList(id: String, night: Boolean) {
		val menu = activity.contextMenu
		if (listSheet.id == id) {
			// It lies under the place
			listSheet.raise()
			menu.close()
		} else {
			val place = if (menu.isVisible) OpenPlace.of(menu, activity.mapView.zoom, sheetRise) else null
			openList(id, night, place?.let { ListOpener(it, listSheet.id, listOpener) })
		}
	}

	/**
	 * Nothing else is over the map then. [opener]: what the list was opened from, null for the page of all of them. What was looked for and has led
	 * to that place is there again with it.
	 */
	private fun openList(id: String, night: Boolean, opener: ListOpener?) {
		if (opener == null) clearSearch() else activity.contextMenu.close()
		// The page of a line, or that of a ride of the journey under way
		transitSheet.leave()
		// Back would lead to OsmAnd's list of favourites, if a place was shown from there
		MapActivity.clearPrevActivityIntent()
		if (listSheet.open(id, night)) {
			listOpener = opener
			showBars()
		}
	}

	/** A tap on the map may have taken all away that is over it. */
	private fun showBars() {
		if (hudContainer.visibility != View.VISIBLE) {
			activity.showMapControls()
		}
	}

	/** Whether the map has the room for one: a route that is planned or followed needs it. */
	val takesList: Boolean get() = app.routingHelper.run { !isFollowingMode && !isRoutePlanningMode && !isPauseNavigation }

	private fun closeList() {
		listOpener = null
		listOnBack.isEnabled = false
		listSheet.close()
	}

	/** Out of the open list, to where it was opened from. */
	private fun leaveList() {
		val opener = listOpener
		val removed = listSheet.edits.removed
		closeList()
		showBars()
		if (opener == null) {
			savedPage.open(state.night, removed)
			return
		}
		// The place may be one of another list
		if (opener.id != null && listSheet.open(opener.id, state.night)) {
			listOpener = opener.before
			listSheet.edits.takeOver(removed)
		} else if (removed != null) {
			offerBack(removed)
		}
		opener.place.show(activity, sheetRise)
		// Else what is under it takes the map for free, and goes where it was before
		activity.supportFragmentManager.executePendingTransactions()
	}

	/** How far it is from the place whose sheet is open, as the crow flies. OsmAnd's own map has OsmAnd's tool for that. */
	fun measureFrom(menu: MapContextMenu) {
		val at = menu.latLon ?: return
		val from = OpenPlace.of(menu, activity.mapView.zoom, sheetRise)
		menu.close()
		// Else it is there for a moment longer, and has the map
		activity.supportFragmentManager.executePendingTransactions()
		if (MapEngine.current == null) {
			MeasurementToolFragment.showInstance(activity.supportFragmentManager, at)
			return
		}
		measuredFrom = from
		showBars()
		measurePage.open(Measured(listOf(at)), state.night)
		measurePage.lookAt(at)
		activity.refreshMap()
	}

	/** Back to the place that it began at. */
	private fun leaveMeasuring() {
		val from = measuredFrom
		endMeasuring()
		from?.show(activity, sheetRise)
	}

	private fun endMeasuring() {
		measuredFrom = null
		measureOnBack.isEnabled = false
		measurePage.close()
		activity.refreshMap()
	}

	/** The word on the map that a place can come back, and that place. */
	private var offered: Pair<Notice, RemovedPlace>? = null

	/** A place was taken out of lists, and for a while it can come back to them. */
	private fun offerBack(removed: RemovedPlace) {
		val menu = activity.contextMenu
		if (menu.isVisible && menu.currentMenuState == MenuState.FULL_SCREEN) {
			// Nobody would see it under a sheet that is all the way up
			menu.openMenuHalfScreen()
		}
		state.notice = Notice(R.string.mine_saved_removed, R.string.mine_undo, removed.says(activity)) { saveSheet.undo(removed) }.also { offered = it to removed }
	}

	/** A trip that was on a while ago, and that nobody has ended. */
	val oldTrip: OldTrip.Offer? get() = plugin.oldTrip.offer

	/** It goes on. */
	fun goOn(trip: OldTrip.Offer) {
		plugin.oldTrip.getOn()
		plugin.oldTrip.offer = null
		activity.restoreNavigationHelper.goOn(trip)
	}

	/** Nobody wants to go there any more. */
	fun dropOldTrip() {
		plugin.oldTrip.offer = null
	}

	/** Right after the start OsmAnd has yet to read the saved places, the parked car among them. */
	private fun withSaved(then: () -> Unit) {
		val saved = app.favoritesHelper
		if (saved.isFavoritesLoaded) {
			then()
			return
		}
		saved.addListener(object : FavoritesListener {
			override fun onFavoritesLoaded() {
				saved.removeListener(this)
				app.runInUIThread { if (!activity.isDestroyed) then() }
			}
		})
	}

	/** The sheet of the parked car, over whatever is open. */
	private fun openCar() = withSaved(::showCar)

	private fun showCar() {
		val car = ParkingSpot(app).point ?: return
		// It is what the map is to show, also on a trip that began while the map was away
		plugin.oldTrip.isNewToMap = false
		closeOsmAndPages()
		closePages()
		val menu = activity.contextMenu
		val zoom = maxOf(activity.mapView.zoom, PLACE_ZOOM)
		if (menu.isVisible && !app.routingHelper.isRoutePlanningMode) {
			// Its sheet takes the place of the one that is there. By the way below OsmAnd writes into that one, also if it was told to go and is gone a moment later
			menu.setMapCenter(LatLon(car.latitude, car.longitude))
			menu.setCenterMarker(true)
			menu.setMapZoom(zoom)
			// Or it is the car's already, and the map comes back to it
			menu.showOrUpdate(LatLon(car.latitude, car.longitude), car.getPointDescription(app), car)
			return
		}
		app.settings.setMapLocationToShow(car.latitude, car.longitude, zoom, car.getPointDescription(app), false, car)
		activity.readLocationToShow()
	}

	/** The car stands where the phone is by now: the open sheet can be there for a while. */
	fun parkHere(menu: MapContextMenu) {
		park(app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) } ?: menu.latLon ?: return)
	}

	/** The car stands [here]. One that was kept somewhere else can be there again for a moment. */
	fun park(here: LatLon) {
		withSaved {
			val spot = ParkingSpot(app)
			val before = spot.kept
			spot.keep(here)
			showCar()
			if (before != null) {
				state.notice = Notice(R.string.mine_parking_moved, R.string.mine_undo) {
					if (isCarOpen) activity.contextMenu.close()
					spot.keep(before)
					activity.refreshMap()
				}
			}
		}
	}

	private val isCarOpen: Boolean
		get() = activity.contextMenu.let { it.isVisible && (it.`object` as? FavouritePoint)?.specialPointType == SpecialPointType.PARKING }

	/** Its street is known by now, which its sheet tells. */
	fun carChanged(car: FavouritePoint) {
		val menu = activity.contextMenu
		val at = menu.latLon
		if (isCarOpen && at != null) {
			// Its head alone. menu.update() builds what is under it anew as well, and what somebody types or turns there at that moment would be gone
			menu.init(at, menu.pointDescription, car, true, false)
			menu.updateMenuUI()
		}
	}

	/** It has been fetched. For a while it can be there again, with all that was noted down. On the way to it, and beside directions, there is no room for that: there it is asked first. */
	fun forgetCar() {
		if (!isNavigating && !app.routingHelper.isRoutePlanningMode) {
			letCarGo()
			return
		}
		AlertDialog.Builder(activity)
			.setTitle(R.string.mine_parking_clear_sure)
			.setPositiveButton(R.string.mine_parking_clear) { _, _ -> letCarGo() }
			.setNegativeButton(R.string.shared_string_cancel, null)
			.show()
	}

	private fun letCarGo() {
		val spot = ParkingSpot(app)
		val kept = spot.forget() ?: return
		activity.contextMenu.close()
		activity.refreshMap()
		state.notice = Notice(R.string.mine_parking_gone, R.string.mine_undo) {
			spot.keep(kept)
			activity.refreshMap()
		}
	}

	/** Home is where the phone is. */
	fun setHome(menu: MapContextMenu) {
		val here = menu.latLon ?: return
		app.favoritesHelper.setSpecialPoint(here, SpecialPointType.HOME, null)
		menu.close()
		activity.refreshMap()
		state.notice = Notice(R.string.mine_home_kept)
	}

	/** A place of the open list: the map goes there, and comes back with the list. */
	private fun openSaved(place: FavouritePoint) {
		val at = LatLon(place.latitude, place.longitude)
		val menu = activity.contextMenu
		val layers = activity.mapLayers
		sheetRise.open {
			menu.setMapCenter(at)
			menu.setCenterMarker(true)
			menu.setMapZoom(maxOf(activity.mapView.zoom, PLACE_ZOOM))
			layers.contextMenuLayer.showContextMenu(at, layers.favouritesLayer.getObjectName(place), place, layers.favouritesLayer)
		}
	}

	/** The question for the key of National Rail. */
	fun askRailKey() = settingsPage.openRailKey(state.night)

	/** That for the key to TomTom. */
	fun askTrafficKey() = settingsPage.openTrafficKey(state.night)

	/** That lies over the sheet of a place, and has the map. */
	val isPlaceCovered: Boolean get() = transitSheet.isOverPlace

	fun transitCard(night: Boolean): BaseCard = transit.card(night)

	/** Whether that card has the journeys, or says why there are none. If not, OsmAnd's own come under it. */
	val plansTransit: Boolean get() = transit.isPlanning

	fun plansTransit(from: LatLon, to: LatLon): Boolean = transit.plans(from, to)

	fun transitRect(): QuadRect? = transit.rect()

	fun showTransitOnMap(): Boolean = transit.showOnMap()

	/**
	 * A tap beside the directions sheet, on nothing of the route: the sheet goes, and the whole map shows the
	 * route. The next tap or Back brings the sheet back, as in Google Maps. For OsmAnd that first tap closes the
	 * directions: the route stayed on the map, under the search bar. False if that is to happen: there is no
	 * route to look at, or a trip is under way and the sheet lies over it.
	 */
	private fun showWholeRoute(): Boolean {
		if (!plugin.isActive || activity.pointToNavigate == null || app.routingHelper.isFollowingMode) {
			return false
		}
		wholeRoute = true
		sheetGone = false
		sheetOnBack.isEnabled = true
		activity.mapRouteInfoMenu.hide()
		return true
	}

	/** Brings the directions sheet back to the whole map with the route. False if the map is not there for it. */
	private fun showRouteSheet(): Boolean {
		if (!wholeRoute) {
			return false
		}
		leaveWholeRoute()
		activity.mapRouteInfoMenu.show()
		return true
	}

	private fun leaveWholeRoute() {
		wholeRoute = false
		sheetOnBack.isEnabled = false
	}

	fun replaces(button: MapButton): Boolean = when (button) {
		is MyLocationButton, is NavigationMenuButton, is Map3DButton, is CompassButton -> true
		is QuickSearchButton, is DrawerMenuButton, is ConfigureMapButton,
		is ZoomInButton, is ZoomOutButton -> state.barVisible || measurePage.isOpen || isMeasuring || stepPage.isOpen || isNavigating || wholeRoute || arrival.hasScreen
		else -> false
	}

	private fun update(button: ComposeMapButton) {
		val active = plugin.isActive
		val visibility = activity.widgetsVisibilityHelper
		val routing = app.routingHelper
		val following = routing.isFollowingMode && !routing.isRoutePlanningMode
		if (wholeRoute) {
			sheetGone = sheetGone || !button.isRouteDialogOpen
			// Something else has the screen now: the sheet, a trip that began or was given up, the sheet of a place
			if (sheetGone && button.isRouteDialogOpen || !routing.isRoutePlanningMode || activity.contextMenu.isVisible) {
				leaveWholeRoute()
			}
		}
		if (!routing.isRoutePlanningMode && !activity.mapRouteInfoMenu.isVisible) {
			mapFit.release()
		}
		val bottomShown = button.areBottomButtonsShown && !wholeRoute
		val routeDialog = button.isRouteDialogOpen || wholeRoute
		val journey = plugin.journeyTrip
		if (following) {
			// By car, by bicycle or on foot from now on
			journey.giveWay()
		}
		if (oldTrip != null && (following || routing.isRoutePlanningMode || plugin.oldTrip.isOfferOver)) {
			// Somebody goes somewhere else by now
			dropOldTrip()
		}
		if (state.searchTitle != null && transitSheet.isOverMap) {
			transitSheet.leave()
		}
		// The place's sheet that it began on is on its way down for a moment longer
		val isPlaceThere = activity.contextMenu.let { it.isActive && it.isVisible }
		if (measurePage.isOpen && (!active || following || routeDialog || routing.isRoutePlanningMode || arrival.isShown || isPlaceThere || transitSheet.isOpen)) {
			// Something else has the map from now on
			endMeasuring()
		}
		isMeasuring = measurePage.isOpen
		if (listSheet.isOpen && (!active || transitSheet.isOverMap || following)) {
			closeList()
		}
		state.isBeside = tidyMap.isBeside
		// The directions to one of its places are not about it
		state.listTitle = if (routing.isRoutePlanningMode) null else listSheet.title

		val alongRoute = following && mapSearch.isOnTrip
		showNavigation(active && following && !routeDialog, alongRoute, button.isNight)
		arrival.follow(button.isNight)
		transit.followMenu(wholeRoute || tidyMap.isBeside)
		pageOnBack.isEnabled = transit.state.isOpened && routeDialog
		// A place opened on a bare map (a tap on an empty spot had cleared the bars away, MapScreenPlugin)
		// brings the bars back with its sheet, as in Google Maps. OsmAnd left them away until the next tap
		if (active && activity.contextMenu.isVisible && hudContainer.visibility != View.VISIBLE) {
			activity.showMapControls()
		}

		state.night = button.isNight
		state.barVisible = active && !following && !routeDialog && !arrival.isShown && !isMeasuring
				&& visibility.shouldShowTopButtons(isSheetHalf() || isPlaceCovered)
				&& (bottomShown || activity.contextMenu.isVisible)
				&& !activity.isTopToolbarActive
		doorNotice.update()
		// The map without a sheet of OsmAnd's, and without a line of public transport that was looked for
		val isBare = state.barVisible && bottomShown && !transitSheet.isOverMap
		state.isBare = isBare
		state.layersVisible = isBare || state.barVisible && (isSheetLow() && !isPlaceCovered || isSheetHalf() && transitSheet.isOverMap)
		showLayer()
		showCompass(active && !routeDialog && !arrival.isShown && !visibility.shouldHideCompass())
		// Not over what was looked for, which has filters of its own in the list
		state.chipsVisible = isBare && state.searchTitle == null && !journey.isOn && !listSheet.isOpen
		// The page of the search asks for the ways to these places itself
		if (state.chipsVisible && !searchPage.state.open) {
			ownWay.follow()
			state.ownPlace = ownWay.goal
		} else {
			ownWay.rest()
		}
		// The location button stays over the low sheet of a place, on its top edge (rideOnSheet), and over a line up to half, as in
		// Google Maps. OsmAnd takes its own away with any sheet
		// On a trip the map is there as a rule, and brought back by a button of its own
		state.locationVisible = active && !routeDialog && !arrival.isShown && (!following || alongRoute)
				&& visibility.shouldShowBackToLocationButton(isSheetLow() || isSheetHalf() && transitSheet.isOverMap)
		state.directionsVisible = active && bottomShown && !following && !routeDialog && !journey.isOn && !arrival.isShown && !transitSheet.isOverMap && !isMeasuring
				// The way back to the directions, which OsmAnd has put away for a road that is to be avoided
				&& (!listSheet.isOpen || routing.isRoutePlanningMode)
		val isHere = app.mapViewTrackingUtilities.isMapLinkedToLocation
		// The map turns with the phone only while it is at the location, and not on a route
		if (routing.isFollowingMode || routing.isRoutePlanningMode) {
			phoneTurn.onRoute()
		} else if (!isHere) {
			phoneTurn.onAway()
		}
		state.location = when {
			app.locationProvider.lastStaleKnownLocation == null -> MapLocation.UNKNOWN
			// Indoors the last fix grows old while the map goes on turning
			isHere && !routing.isFollowingMode && phoneTurn.isOn -> MapLocation.TURNING
			app.locationProvider.lastKnownLocation == null -> MapLocation.PAST
			else -> if (isHere) MapLocation.HERE else MapLocation.AWAY
		}

		// A search ends where a trip begins, and one that began on the trip with that
		if (state.searchTitle != null && (if (mapSearch.isOnTrip) !routing.isFollowingMode else following)) {
			mapSearch.clear()
		}
		state.routeSearchVisible = active && following && !routeDialog && !alongRoute && routing.isRouteCalculated
				&& !activity.contextMenu.isVisible
		state.wholeRouteVisible = state.routeSearchVisible
		// A page of OsmAnd's over all of it, its settings for example, has the way back for itself
		val hasPage = activity.supportFragmentManager.backStackEntryCount > 0
		val hasRoom = state.searchTitle != null && !listSheet.isOpen && !hasPage
				&& (isBare || alongRoute && !routeDialog && !activity.contextMenu.isVisible)
		clearOnBack.isEnabled = hasRoom
		measureOnBack.isEnabled = isMeasuring && !hasPage
		// The directions to one of the places found have the map to themselves, and so has a list of saved ones
		val pinsAway = routeDialog || routing.isRoutePlanningMode || following && !alongRoute || listSheet.isOpen
		if (plugin.searchPins.isAway != pinsAway) {
			plugin.searchPins.isAway = pinsAway
			// The pins of this round may be drawn already
			activity.refreshMap()
		}
		// So a route stands out, or where a bus goes, and on foot there is still something to go by
		EngineOverlays.setQuiet(EngineOverlays.Quiet.WAY, routing.isRoutePlanningMode || transitSheet.isOpen || journey.isOn)
		EngineOverlays.setQuiet(EngineOverlays.Quiet.TRIP, following && routing.appMode.isDerivedRoutingFrom(ApplicationMode.CAR))
		quickStart.follow()
		startOnBack.isEnabled = quickStart.isWaiting && isBare && !hasPage
		tidyMap.follow(isBare && !hasPage && !quickStart.isWaiting)
		foundList.state.bar = if (alongRoute) navigation.covered else 0
		foundList.follow(hasRoom, state.night)
		mapSearch.follow(hasRoom)
		val hasListRoom = isBare && !hasPage && !routing.isRoutePlanningMode && !transitSheet.isOpen
		listOnBack.isEnabled = listSheet.isOpen && hasListRoom
		listSheet.follow(hasListRoom, state.night)
		followSheet.follow(isBare && state.searchTitle == null && !transitSheet.isOpen && !listSheet.isOpen, !routing.isRoutePlanningMode && !routing.isFollowingMode && !routeDialog, state.night)

		button.setShown(state.locationVisible || state.directionsVisible || state.routeSearchVisible)
		layersButton.setShown(state.layersVisible || state.compassVisible)
		updateHudPadding()

		putAwayOsmAndsScale()
		// Not on the road, as in Google Maps, and not over the page at the end of a trip. Whoever measures has it all the time
		scale.update(active && !following && !arrival.isShown, state.night, isMeasuring)
	}

	/** Whether the map shows more than it does by itself. Not looked at with every picture of the map. */
	private fun showLayer() {
		val now = SystemClock.uptimeMillis()
		if (now >= layersKnownUntil || layersSheet.state.open) {
			layersKnownUntil = now + LAYERS_MILLIS
			state.hasLayer = layersSheet.isAnyOn
		}
	}

	/** The compass is there while the map is turned or leans back, and a moment longer, unless OsmAnd's settings want it always or never. */
	private fun showCompass(isPossible: Boolean) {
		val wish = app.mapButtonsHelper.compassButtonState.visibility
		state.turn = activity.mapView.rotate
		val isShown = isPossible && wish != CompassVisibility.ALWAYS_HIDDEN
		val isNeeded = isShown && (wish == CompassVisibility.ALWAYS_VISIBLE || state.turn != 0f || MapEngine.leansByHand())
		if (isNeeded || !isShown) {
			hudContainer.removeCallbacks(compassOver)
			isCompassLeaving = false
			state.compassVisible = isNeeded
		} else if (state.compassVisible && !isCompassLeaving) {
			isCompassLeaving = true
			hudContainer.postDelayed(compassOver, COMPASS_MILLIS)
		}
	}

	/** The new engine's map has one of its own ([MapScale]). OsmAnd's goes out of the screen, as it shows and hides it itself. */
	private fun putAwayOsmAndsScale() {
		val scale = activity.findViewById<View>(R.id.map_ruler_layout) ?: return
		val shift = if (areWidgetsAway || plugin.isActive && MapEngine.current != null) WIDGETS_AWAY_PX else 0f
		if (scale.translationY != shift) {
			scale.translationY = shift
		}
	}

	/** Where the map ends for the eye, in pixels from the top: at a sheet, or over the phone's own bar, which OsmAnd keeps the buttons clear of. */
	private fun mapFoot(): Int {
		if (roundButtons.isShown && roundButtons.height > 0) {
			hud.getLocationInWindow(spot)
			buttonsFoot = spot[1] + roundButtons.bottom + AndroidUtils.dpToPx(activity, 8f)
		}
		val sheet = if (routeButtons.state.location) routePoints.sheetTop else null
		return sheet ?: minOf(sheetEdge, buttonsFoot ?: (hudContainer.parent as View).height)
	}

	/** A place's sheet while it is on an upright screen, where it comes up from the bottom. */
	private fun sheet(): View? {
		val menu = activity.contextMenu
		if (!menu.isVisible || menu.isLandscapeLayout) {
			return null
		}
		return activity.findViewById<View>(R.id.context_menu_main)?.takeIf { it.isShown }
	}

	/** How high that is, or the one of ours that lies over it: in OsmAnd's words. 0 without one. */
	private fun sheetState(): Int = transitSheet.menuState?.takeIf { isPlaceCovered || transitSheet.isOverMap }
		?: if (sheet() != null) activity.contextMenu.currentMenuState else 0

	/** True while a place's sheet shows no more than its name, kind and buttons: its low state. */
	private fun isSheetLow(): Boolean = sheetState() == MenuState.HEADER_ONLY

	/** What was looked for stays to be read, and its cross at hand, until the sheet covers the map: as in Google Maps. */
	private fun isSheetHalf(): Boolean = sheetState() == MenuState.HALF_SCREEN

	/**
	 * The round buttons stand on the top edge of a place's sheet and go with it, as in Google Maps: their own
	 * place is the bottom of the screen, which the sheet covers. A sheet that a finger moves takes them along
	 * at each frame, one that comes or goes in a glide. The list of the places found is such a sheet as well, up to
	 * half of the screen. Called before each frame of the window.
	 */
	private fun rideOnSheet() {
		val sheet = sheet()
		// On a screen on its side our sheets leave the strip free that the buttons are in
		val isBeside = (hudContainer.width + AndroidUtils.dpToPx(activity, RisingSheet.WIDEST_DP)) / 2 < roundButtons.left
		val height = sheetState()
		if (height != sheetHeight) {
			// What update() shows goes by how high the sheet is, and OsmAnd calls it with a frame of its map: a
			// sheet that goes up or down need not move the map
			sheetHeight = height
			activity.refreshMap()
		}
		var shift = 0f
		val under = if (sheet != null) {
			sheet.getLocationInWindow(spot)
			spot[1]
		} else {
			higher(if (isBeside) null else higher(edgeOfOurs(spot), higher(measurePage.edge(spot), stepPage.edge(spot))), navigation.edge(spot))
		}
		// One that comes up over the other takes them along once it is the higher one
		val top = higher(under, if (isBeside) null else transitSheet.edge(spot))
		sheetEdge = top ?: Int.MAX_VALUE
		if (top != null) {
			hud.getLocationInWindow(spot)
			shift = minOf(0, top - (spot[1] + roundButtons.bottom)).toFloat()
		}
		if (shift == rideShift) {
			return
		}
		val jump = abs(shift - rideShift) > AndroidUtils.dpToPx(activity, RIDE_JUMP_DP)
		rideShift = shift
		if (sheetSwap.isGliding) {
			if (rideGlides) {
				roundButtons.animate().cancel()
				rideGlides = false
			}
			roundButtons.translationY = shift
		} else if (jump || rideGlides) {
			rideGlides = true
			roundButtons.animate().translationY(shift).setDuration(RIDE_MILLIS)
				.withEndAction { rideGlides = false }.start()
		} else {
			roundButtons.translationY = shift
		}
	}

	/** Where the sheet begins that one of our lists is in, or the journey under way. */
	private fun edgeOfOurs(spot: IntArray): Int? = higher(higher(foundList.edge(spot), followSheet.edge(spot)), listSheet.edge(spot))

	/** Of two edges of sheets, in pixels from the top; null for one that is away. */
	private fun higher(one: Int?, other: Int?): Int? = if (one == null || other != null && other < one) other else one

	/**
	 * The name of the place whose sheet is open stands in the search bar, with a cross that closes the sheet and takes
	 * the pin off the map, as in Google Maps. Called before each frame: a name can come after its sheet.
	 */
	private fun namePlace() {
		val menu = activity.contextMenu
		val isOpen = menu.isActive && menu.isVisible
		val name = when {
			isOpen -> menu.titleStr?.ifBlank { null }
			transitSheet.isOverMap -> transitSheet.title
			// The bar goes with the name in it, and comes back so when the directions there are left
			app.routingHelper.isRoutePlanningMode -> state.placeTitle
			else -> null
		}
		if (name != state.placeTitle) {
			state.placeTitle = name
		}
		// A pin that somebody dropped has no name, only an address
		val beside = if (isOpen && menu.pointDescription?.isLocation == false) name else null
		if (beside != nameByPin) {
			nameByPin = beside
			MapEngine.namePin(beside)
			activity.refreshMap()
		}
		if (isOpen != isPlaceOpen) {
			isPlaceOpen = isOpen
			if (isOpen) {
				mapSearch.onPlaceOpened()
			}
		}
		val place = if (isOpen) menu.`object` else null
		if (place !== openPlace) {
			openPlace = place
			searchPage.onOpened(place)
		}
	}

	private fun showNavigation(shown: Boolean, isSearching: Boolean, night: Boolean) {
		if (areWidgetsAway != (shown || arrival.hasScreen)) {
			areWidgetsAway = !areWidgetsAway
			// Out of the screen rather than hidden: OsmAnd shows and hides these itself
			val shift = if (areWidgetsAway) WIDGETS_AWAY_PX else 0f
			WIDGET_PANELS.forEach { activity.findViewById<View>(it)?.translationY = shift }
		}
		navigation.show(shown, isSearching, activity.contextMenu.isVisible, night)
	}

	/** Keeps OsmAnd's own widgets and buttons clear of our bars. */
	private fun updateHudPadding() {
		val topDp = when {
			isNavigating -> TURN_PANEL_DP
			state.chipsVisible -> BAR_HEIGHT_DP + CHIPS_HEIGHT_DP
			state.barVisible || measurePage.isOpen -> BAR_HEIGHT_DP
			else -> 0
		}
		// The card with the next turn may have the one after it hanging under it, just over the compass
		val top = maxOf(AndroidUtils.dpToPx(activity, topDp.toFloat()), if (isNavigating) navigation.covered - AndroidUtils.getStatusBarHeight(activity) else 0)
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

	/** So many of OsmAnd's cells of 8 dp they take. */
	private fun roundButtonsPosition(): ButtonPositionSize {
		val both = (state.locationVisible || state.wholeRouteVisible) && (state.directionsVisible || state.routeSearchVisible)
		val one = if (state.wholeRouteVisible || state.routeSearchVisible) 9 else 8
		return ButtonPositionSize("mine_round_buttons", one, ButtonPositionSize.POS_RIGHT, ButtonPositionSize.POS_BOTTOM)
			.setSize(one, if (both) 2 * one else one)
			.setMoveVertical()
	}

	private fun layersPosition(): ButtonPositionSize =
		ButtonPositionSize("mine_layers", 7, ButtonPositionSize.POS_RIGHT, ButtonPositionSize.POS_TOP)
			.setSize(7, if (state.layersVisible && state.compassVisible) 13 else 7)
			.setMoveVertical()

	/** OsmAnd's own button does the work, so its rules (permissions, modes) stay in one place. */
	private fun click(@IdRes id: Int) {
		activity.findViewById<View>(id)?.callOnClick()
	}

	fun openMenu() = menuCard.open(state.night)

	/** "Save to list" for the place whose sheet is open. False for a place that is in no list, like home. */
	fun savePlace(menu: MapContextMenu, night: Boolean): Boolean = saveSheet.open(menu, night)

	/**
	 * The location button. On a map that is at the location already it turns the map with the phone, and at the
	 * next tap north up again, as in Google Maps ([PhoneTurn]); OsmAnd's button does nothing there. Not on a
	 * route, and not while the map is still on its way to the location. Over a place's sheet OsmAnd's button
	 * does nothing either (it is not on the screen then): the map goes to the location, and the sheet stays.
	 */
	fun goToMyLocation() {
		foundList.makeRoom()
		followSheet.makeRoom()
		listSheet.makeRoom()
		if (transitSheet.isOpen && !isPlaceCovered) {
			transitSheet.sheet.moveTo(SheetHeight.LOW)
		}
		if (mapSearch.isOnTrip) {
			mapSearch.followTrip()
		}
		val tracking = app.mapViewTrackingUtilities
		val routing = app.routingHelper
		// A location must be known to turn the turning with the phone on, not to turn it off: OsmAnd forgets
		// the location two minutes after its last fix, indoors as a rule, and the map goes on turning
		val known = app.locationProvider.lastKnownLocation != null || phoneTurn.isOn
		if (plugin.isActive && known && tracking.isMapLinkedToLocation
			&& !tracking.isMovingToMyLocation && !routing.isFollowingMode && !routing.isRoutePlanningMode) {
			phoneTurn.toggle()
			activity.refreshMap()
		} else if (activity.contextMenu.isVisible && OsmAndLocationProvider.isLocationPermissionAvailable(activity)) {
			if (isSheetHalf()) {
				// The location would come to lie behind it
				if (transitSheet.isOpen) transitSheet.sheet.moveTo(SheetHeight.LOW) else activity.contextMenu.openMenuHeaderOnly()
			}
			glideToLocation()
			// The sheet keeps the map where its place shows, and would take it back there when its own layout
			// changes. Not from here on: OsmAnd's word for a map that is set elsewhere on purpose
			activity.contextMenu.updateMapCenter(null)
		} else {
			val isOld = app.locationProvider.lastKnownLocation == null
			if (isOld && app.locationProvider.lastStaleKnownLocation == null && OsmAndLocationProvider.isLocationPermissionAvailable(activity)) {
				lookForLocation()
			} else {
				if (isOld && tracking.isMapLinkedToLocation) {
					// Until a fix comes such a map stays where it was when the app was left, and OsmAnd takes it to be there
					tracking.isMapLinkedToLocation = false
				}
				glideToLocation()
			}
		}
		tellOfLocation()
	}

	/** OsmAnd's own way there where it asks for something first, or has a word for who does not see the map; on a trip the map is nearer by. */
	private fun glideToLocation() {
		val provider = app.locationProvider
		val location = provider.lastKnownLocation ?: provider.lastStaleKnownLocation
		if (location != null && plugin.isActive && !app.routingHelper.isFollowingMode && !app.accessibilityEnabled()
			&& OsmAndLocationProvider.isLocationPermissionAvailable(activity)) {
			if (!app.mapViewTrackingUtilities.isMapLinkedToLocation) {
				phoneTurn.goTo(location)
			}
		} else if (activity.contextMenu.isVisible) {
			app.mapViewTrackingUtilities.backToLocationImpl()
		} else {
			click(R.id.map_my_location_button)
		}
	}

	/** The map goes there with the first fix. OsmAnd does the same with a word on its satellite data. */
	private fun lookForLocation() {
		app.mapViewTrackingUtilities.setMapLinkedToLocation(true)
		if (app.settings.isInternetConnectionAvailable(true)) {
			app.locationProvider.redownloadAGPS()
		}
	}

	/** What was said last of the location. */
	private var ofLocation: Notice? = null

	/** Why the location is not to be seen, or is an old one, and what to do about it. */
	private fun tellOfLocation() {
		val notice = locationNotice.find()
		if (state.barVisible) {
			// With nothing to say it takes away its own word only, and not the "Undo" of something else
			if (notice != null || state.notice === ofLocation) {
				state.notice = notice
			}
			ofLocation = notice
		} else if (notice != null) {
			app.showShortToastMessage(notice.text)
		}
	}

	/** The location button beside the directions: where the phone is, in the middle of the map above their sheet. */
	private fun lookAtMyLocation() {
		val here = lastFix.get()
		if (here == null || !app.routingHelper.isRoutePlanningMode) {
			click(R.id.map_my_location_button)
		} else if (transitSheet.isOpen) {
			transitSheet.lookAt(here, HERE_METRES)
		} else if (stepPage.isOpen) {
			stepPage.lookAt(here, HERE_METRES)
		} else {
			mapFit.look(here, HERE_METRES)
		}
		tellOfLocation()
	}

	/** The compass: north up and level again. */
	fun turnNorth() = phoneTurn.setNorthUp()

	/** A long press on it: what turns the map, in OsmAnd's own list. */
	fun chooseTurning() = CompassModeWidgetDialogController.showDialog(activity)

	/** Without a place that they are to lead to, the page that finds one comes first: OsmAnd opens its sheet with nothing in it yet. */
	fun openDirections() {
		val routing = app.routingHelper
		if (routing.isRoutePlanningMode || routing.isFollowingMode || routing.isPauseNavigation || app.targetPointsHelper.pointToNavigate != null) {
			click(R.id.map_route_info_button)
		} else {
			searchPage.openForWay(state.night)
		}
	}

	/** Directions to the place whose sheet is open, by what [open] does: when they are left, it is there again. */
	fun openDirectionsTo(menu: MapContextMenu, open: () -> Unit) {
		// A trip there may have been about to begin: now the way is to be looked at first
		quickStart.giveUp()
		tidyMap.openDirections(menu, open)
	}

	/** See [TidyMap.openBeside]. */
	val isOpeningBeside: Boolean get() = tidyMap.isOpening

	/** A place is about to open: see [TidyMap.openBeside]. */
	fun makeWayForPlace() = tidyMap.makeWay()

	fun placeClosed() {
		if (quickStart.isWaitingFor(activity.contextMenu.latLon)) {
			// Whoever closes its sheet does not want to be led there any more
			callOffStart()
		}
		tidyMap.placeClosed()
	}

	/** The trip that was to begin with its route does not. */
	private fun callOffStart() {
		LOG.info("Map screen: the trip is called off before it began")
		quickStart.giveUp()
		tidyMap.callOff()
	}

	/** Whether a place that is to be shown waits for the directions to make room for it. An open list goes: that is not one of its places. */
	fun makeRoomForPlace(): Boolean {
		if (tidyMap.isPlaceComing) {
			if (plugin.isPlaceHandedOver) {
				closeOsmAndPages()
			}
			closePages()
			closeList()
		}
		plugin.isPlaceHandedOver = false
		return tidyMap.makeRoom().also { isWaiting ->
			if (isWaiting) {
				leaveWholeRoute()
			}
		}
	}

	/** Whether the sheet of a place has a button that begins the trip there. */
	fun canStartTo(menu: MapContextMenu): Boolean = quickStart.isPossible(menu.latLon)

	/** A trip begins once its route is there. */
	val isStarting: Boolean get() = quickStart.isWaiting

	/** That to the place whose sheet is open. */
	fun isStartingTo(menu: MapContextMenu): Boolean = quickStart.isWaitingFor(menu.latLon)

	/** The trip to the place whose sheet is open begins at once. */
	fun startTo(menu: MapContextMenu) {
		val to = menu.latLon ?: return
		if (quickStart.isWaitingFor(to)) {
			// Tapped twice
			return
		}
		tidyMap.openDirections(menu) { quickStart.start(to, menu.pointDescriptionForTarget) }
	}

	fun routeFound() = quickStart.routeFound()

	private fun leaveDirections() {
		leaveWholeRoute()
		tidyMap.leaveDirections()
	}

	/** Nothing of ours is to lie over the map, or over the page that comes next. */
	fun closePages() {
		if (searchPage.state.open) searchPage.close()
		if (savedPage.state.open) savedPage.close()
		settingsPage.closeAll()
		menuCard.close()
		layersSheet.close()
		areasSheet.close()
		kindsSheet.close()
		saveSheet.close()
		if (measurePage.isOpen) endMeasuring()
		stepPage.close()
		// What is asked beside the directions has a window of its own, which would be there without them
		timeWindow.close()
		transit.options.close()
		wayOptions.close()
	}

	/** Something comes that is to have the map, and is no place: the way that a link asks for, a trip by a shortcut of the launcher, a track out of a file. */
	fun clearPages() {
		if (quickStart.isWaiting) callOffStart()
		closeOsmAndPages()
		closePages()
		closeList()
		clearSearch()
	}

	/**
	 * The way that a link asks for opens once its time has come. A link may have started the app: then the maps are opened first, and the trip has to be there again that
	 * the app was ended on, since somebody is asked then what the link is to be for that.
	 */
	fun openLinkedWay() {
		hudContainer.removeCallbacks(takeLinkedWay)
		val way = plugin.linkedWay
		if (way == null || !app.settings.MAP_ACTIVITY_ENABLED) {
			return
		}
		val areMapsComing = app.isApplicationInitializing && !app.resourceManager.isIndexesLoadedOnStart
		// Nobody waits long for a trip: it may have nowhere to go by now
		val isTripComing = app.settings.FOLLOW_THE_ROUTE.get() && !app.routingHelper.run { isFollowingMode || isPauseNavigation } && tripLooks < MOST_TRIP_LOOKS
		if (areMapsComing || isTripComing) {
			if (!app.isApplicationInitializing) {
				// Before that nobody has looked for the trip
				tripLooks++
			}
			hudContainer.postDelayed(takeLinkedWay, LINK_STEP_MILLIS)
			return
		}
		plugin.linkedWay = null
		openWay(way)
	}

	/** OsmAnd's settings, its own search, the pin for a spot on the map, and what it shows beside its map, lie over all of ours. */
	private fun closeOsmAndPages() {
		activity.fragmentsHelper.dismissSettingsScreens()
		activity.fragmentsHelper.closeQuickSearch()
		if (activity.dashboard.isVisible) {
			activity.dashboard.hideDashboard()
		}
		val manager = activity.supportFragmentManager
		if (activity.fragmentsHelper.selectMapLocationFragment != null && !manager.isStateSaved) {
			SelectLocationController.getExistedInstance<Any>(app)?.setLocationSelectionHandler(NoSpot)
			// A saved place is moved under that pin as well, and the map takes no tap until that is over
			activity.mapLayers.contextMenuLayer.quitMovingMarker()
			manager.popBackStack()
		}
	}

	/** An end of a way was chosen on the map, or not. */
	internal fun spotChosen(kept: SearchPage.Kept, spot: LatLon?) = searchPage.spotChosen(kept, spot)

	/**
	 * The way that a link asks for: its directions, whatever was open. One end of it, or both, may be there in words only, as the address of a shop is: that is looked for on our
	 * search page first. On a trip there is one already, and somebody is asked what this is to be for it.
	 */
	private fun openWay(link: WayLink) {
		val from = link.from
		val to = link.to
		LOG.info("Map screen: a link asks for a way" + (if (from == null) "" else ", from another place") + link.by?.let { ", $it" }.orEmpty())
		clearPages()
		val isOnTrip = app.routingHelper.run { isFollowingMode || isPauseNavigation }
		val stops = link.stops.mapNotNull { stop -> stop.at?.let { AskedStop(it, describe(stop)) } }
		when {
			to.at != null && (isOnTrip || from == null || from.at != null) -> {
				val way = AskedWay(to.at, describe(to), from?.at, from?.let { describe(it) }, link.by, link.profile?.let { ApplicationMode.valueOfStringKey(it, null) }, stops)
				if (link.goes && from == null && !isOnTrip) setOff(way) else findWay(way)
			}
			isOnTrip -> searchPage.searchFor(to.words.orEmpty(), state.night)
			else -> searchPage.openForWay(state.night, link, stops)
		}
	}

	/**
	 * A trip on the home screen begins with the tap on it, once the phone has found itself and the way. The directions are there for it where the app may not know where the phone is,
	 * and where that is so far away by now that somebody would first look how to come there.
	 */
	private fun setOff(way: AskedWay) {
		val isFar = app.locationProvider.lastKnownLocation != null && !quickStart.isPossible(way.to)
		if (isFar || !OsmAndLocationProvider.isLocationPermissionAvailable(app)) findWay(way) else quickStart.start(way.to, way.name, way.mode(app), way.stops)
	}

	/** Without a name OsmAnd looks up what is there. */
	private fun describe(end: LinkedEnd): PointDescription = end.name.let { name ->
		PointDescription(if (name == null) PointDescription.POINT_TYPE_LOCATION else PointDescription.POINT_TYPE_ADDRESS, name.orEmpty())
	}

	/** What another app has handed over, an address in most cases, is looked for as if somebody had typed it and pressed the search key. [at]: the spot that came with it. */
	fun searchFor(words: String, at: LatLon?) {
		LOG.info("Map screen: another app has handed over words to look for" + if (at == null) "" else ", with a spot")
		if (quickStart.isWaiting) callOffStart()
		closeOsmAndPages()
		closePages()
		if (at != null) {
			app.mapViewTrackingUtilities.isMapLinkedToLocation = false
			activity.mapView.setLatLon(at.latitude, at.longitude)
			activity.mapView.setIntZoom(SPOT_ZOOM)
		}
		searchPage.searchFor(words, state.night, at)
	}

	/** For whoever asks OsmAnd for its search: a shortcut of the launcher, a key, OsmAnd's own menu. */
	fun showSearch() {
		if (!searchPage.state.open) {
			closePages()
			openSearch()
		}
	}

	/** A tap on the search bar: what stands in it can be searched for, or typed over. */
	fun openSearch() {
		// Whoever looks for something else does not want to be led there, nor to have the directions there open behind the page
		if (quickStart.isWaiting) callOffStart()
		if (tidyMap.isBeside) {
			// What is looked for from there is another stop, or where to go instead
			activity.contextMenu.close()
			choosePoint(if (app.routingHelper.isPublicTransportMode) PointType.TARGET else PointType.INTERMEDIATE)
			return
		}
		if (listSheet.isOpen) {
			// Its name is not what one looks for
			searchPage.open("", state.night)
			return
		}
		// The street that OsmAnd found beside a dropped pin is not the name of anything
		val place = state.placeTitle?.takeIf { transitSheet.isOverMap || activity.contextMenu.`object` != null }
		searchPage.open(state.searchTitle ?: place.orEmpty(), state.night)
	}

	/** The arrow in the search bar: back to what the search page found, or from a place that was tapped to the map. */
	fun backFromTitle() {
		val menu = activity.contextMenu
		val fromPage = searchPage.hasOpened(menu)
		when {
			transitSheet.isOpen -> transitSheet.back()
			tidyMap.isBeside -> menu.close()
			listSheet.isOpen -> if (menu.isVisible) menu.close() else leaveList()
			// A place of those found: the list has the others
			state.searchTitle != null && menu.isVisible -> menu.close()
			state.searchTitle != null -> openSearch()
			fromPage -> {
				menu.close()
				searchPage.reopen(state.night)
			}
			else -> menu.close()
		}
	}

	/** OsmAnd's directions ask for a place (a route's start, its end, a stop on the way): our search page finds it. */
	fun choosePoint(point: PointType) {
		// The trip is not to begin while somebody still says where it goes
		quickStart.giveUp()
		searchPage.open("", state.night, point)
	}

	fun searchArea() = mapSearch.searchArea()

	/** The list of the places found, or of saved ones, leaves no more of the map than the search bar. */
	val isListFull: Boolean get() = foundList.isFull || listSheet.isFull

	/** Between the search bar and the list there is room for some pins, and for the button of the layers. That of saved places is lower at half height. */
	val isListUp: Boolean get() = foundList.isInTheWay || listSheet.isFull

	/** A place of the list: the map goes there, and comes back with the list. */
	private fun openFound(place: Amenity) {
		mapSearch.leave(place)
		searchPage.openFound(place)
	}

	private fun isMoreToCome(place: Amenity): Boolean = searchPage.isMoreToCome(place)

	/** Where the open sheet of a place goes back to before it closes. */
	val sheetRestState: Int get() = sheetRise.restState

	/** There is more on the open sheet of a place than when it came. */
	fun raiseSheet() = sheetRise.raise()

	/**
	 * Where the tip of a place's pin goes when its sheet reaches up to [edge]: into the middle of the map that this and the
	 * search bar leave, as in Google Maps. Null for a sheet that leaves the middle of the screen free.
	 */
	fun pinOver(edge: Int): Int? {
		if (edge * 2 > activity.mapView.currentRotatedTileBox.pixHeight) {
			return null
		}
		val covered = if (isNavigating) navigation.covered
			else AndroidUtils.getStatusBarHeight(activity) + AndroidUtils.dpToPx(activity, BAR_HEIGHT_DP.toFloat())
		return (covered + edge) / 2 + AndroidUtils.dpToPx(activity, PIN_MIDDLE_DP)
	}

	/** Directions to a place of the list, which is there again when they are left. */
	private fun findWayTo(place: Amenity) = findWay(AskedWay(place.location, describe(place)))

	private fun describe(place: Amenity) =
		PointDescription(PointDescription.POINT_TYPE_POI, shownName(app, place).ifEmpty { placeKind(place) })

	/** The search along the route of a trip: what one stops for first, or anything that is typed. */
	fun openRouteSearch() = kindsSheet.openForTrip(state.night, app.routingHelper.appMode,
		{ searchPage.open("", state.night) }, if (voice.isThere) voice::listen else null)

	/** The map of a trip shows all of the way that is left, or goes back to where that is. */
	val isWholeTrip: Boolean get() = navigation.isWhole

	fun showWholeTrip() = navigation.toggleWhole()

	/** The trip has come to its end: our page about it. False if OsmAnd's is to open. */
	fun showArrival(): Boolean = plugin.isActive && arrival.show(state.night)

	private fun findCarParks(at: LatLon) {
		placeKinds.of(CAR_PARK)?.let { mapSearch.show(KindSearch(it, it.title, around = at)) }
	}

	/**
	 * Whether a place is a stop on the way before it is another end of it: on a trip, and where a route is planned that does not
	 * go there yet. [name]: what it is called, as the sign of a large one can be some way from where the route goes.
	 */
	fun takesStop(at: LatLon, name: String): Boolean = isNavigating
		|| tidyMap.isPlanning && !app.routingHelper.isPublicTransportMode && activity.pointToNavigate != null
			&& app.targetPointsHelper.allPoints.none { point ->
				MapUtils.getDistance(point.latLon, at).let { it < SAME_PLACE_METRES || it < SAME_NAME_METRES && point.onlyName == name }
			}

	/**
	 * The way goes by that place, after those of its stops that come before it. The map is that of the trip again, or of the
	 * directions with their sheet.
	 */
	fun addStop(at: LatLon, description: PointDescription) {
		val index = mapSearch.stopsBefore(at)
		val isPlanning = tidyMap.isPlanning
		if (!isPlanning) {
			clearSearch()
		}
		app.targetPointsHelper.navigateToPoint(at, true, index, description)
		if (isPlanning) {
			mapFit.release()
			activity.contextMenu.close()
		} else {
			app.mapViewTrackingUtilities.backToLocationImpl()
			app.showShortToastMessage(app.getString(R.string.mine_stop_added, description.name))
		}
		LOG.info("Map screen: a stop is added to the ${if (isPlanning) "route" else "trip"}, number ${index + 1}")
	}

	/** How long it takes to home or to work. Null while nobody knows. */
	fun timeTo(place: Shortcut): Drive? = ownWay.timeTo(place)

	/** The chip of home or work: the way there, by what it has told the time of. */
	fun goTo(place: Shortcut) {
		withSaved {
			val point = place.point ?: app.favoritesHelper.getSpecialPoint(place.type)
			if (point != null) {
				LOG.info("Map screen: the way to a place of one's own is asked for")
				findWay(AskedWay(LatLon(point.latitude, point.longitude), PointDescription(PointDescription.POINT_TYPE_POI, place.title)))
			}
		}
	}

	/** Directions to a place whose sheet is not open. */
	private fun findWay(way: AskedWay) {
		if (way.from == null && !OsmAndLocationProvider.isLocationPermissionAvailable(app)) {
			plugin.waitingWay = way
			ActivityCompat.requestPermissions(activity,
				arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
				OsmAndLocationProvider.REQUEST_LOCATION_PERMISSION)
			return
		}
		val routing = app.routingHelper
		if (routing.isFollowingMode || routing.isPauseNavigation) {
			// On a trip OsmAnd asks what it is to be: a stop on the way, or where the trip goes
			DirectionsDialogs.addWaypointDialogAndLaunchMap(activity, way.to.latitude, way.to.longitude, way.name)
			return
		}
		val targets = app.targetPointsHelper
		targets.removeAllWayPoints(false, true)
		way.stops.forEachIndexed { index, stop -> targets.navigateToPoint(stop.at, false, index, stop.name) }
		targets.navigateToPoint(way.to, true, -1, way.name)
		activity.mapActions.enterRoutePlanningModeGivenGpx(null, way.mode(app), way.from, way.fromName, true, true, MenuState.HEADER_ONLY, null)
		tidyMap.showDirections()
	}

	/** Somebody has answered whether the app may know where the phone is: directions from there go on now, or ask where else they are to begin. */
	fun onLocationAllowed(isAllowed: Boolean) {
		val way = plugin.waitingWay ?: return
		plugin.waitingWay = null
		if (isAllowed) findWay(way) else searchPage.openForWay(state.night, way)
	}

	/** The cross in the search bar: what was found goes, and so does the place whose sheet is open. */
	fun clearSearch() {
		if (tidyMap.isBeside) {
			// The directions are back, and what led to them is there after them
			activity.contextMenu.close()
			return
		}
		clearOnBack.isEnabled = false
		if (transitSheet.isOverMap) {
			transitSheet.close()
		}
		activity.contextMenu.close()
		mapSearch.clear()
	}

	fun openLayers() = layersSheet.open(state.night)

	/** All kinds of places: behind the last of the chips. */
	fun openKinds() {
		if (quickStart.isWaiting) callOffStart()
		kindsSheet.open(state.night)
	}

	/** The microphone of the search bar. */
	fun listen() {
		if (quickStart.isWaiting) callOffStart()
		voice.listen()
	}

	private fun openConfigureMap() {
		// It would lie over that
		transitSheet.leave()
		MapActivity.clearPrevActivityIntent()
		activity.dashboard.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP,
			AndroidUtils.getCenterViewCoordinates(layersButton))
	}

	fun showCategory(category: MapCategory) {
		if (quickStart.isWaiting) callOffStart()
		mapSearch.showCategory(category)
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
		val LOG = PlatformUtil.getLog(MapScreen::class.java)
		/** OsmAnd's word for it. */
		const val CAR_PARK = "parking"
		/** A link that has to wait looks this often whether its time has come, and so often for a trip that is to come back: ten seconds. */
		const val LINK_STEP_MILLIS = 250L
		const val MOST_TRIP_LOOKS = 40
		const val BAR_HEIGHT_DP = 60
		const val CHIPS_HEIGHT_DP = 48
		const val TURN_PANEL_DP = 112
		const val TRIP_PANEL_DP = 84
		const val WIDGETS_AWAY_PX = -20000f
		const val COMPASS_MILLIS = 1600L
		const val LAYERS_MILLIS = 500L
		// The round buttons on a sheet: so far from one frame to the next is a sheet that came or went, not a
		// finger's work, and so long they take to go along
		const val RIDE_JUMP_DP = 64f
		/** From the tip of a place's pin to its middle, and from the top of the sheet's shadow to the sheet, by half. */
		const val PIN_MIDDLE_DP = 30f
		/** What the pin at the destination needs beyond the margin that OsmAnd leaves around a route. */
		const val PIN_ROOM_DP = 14f
		const val RIDE_MILLIS = 200L
		/** The map goes at least so near to a place that is opened from a list. */
		const val PLACE_ZOOM = 17
		const val TRIP_ZOOM = 17
		const val SPOT_ZOOM = 16
		/** A place that is so near to a point of the route is that point, and one of its name if it is so near. */
		const val SAME_PLACE_METRES = 15.0
		const val SAME_NAME_METRES = 300.0
		/** So much around the phone, to each side, is shown beside the directions. */
		const val HERE_METRES = 250.0
		/** By then the sheet of a place is where it belongs, and so is the map. */
		const val WARM_UP_MILLIS = 900L
		/** By then the map is on the screen. */
		const val KNOWN_PLACES_MILLIS = 2500L
		// The scale bar too: it showed through behind the speed, and Google Maps has none on the road
		val WIDGET_PANELS = listOf(R.id.top_widgets_panel, R.id.map_left_widgets_panel,
			R.id.map_right_widgets_panel, R.id.map_bottom_widgets_panel, R.id.lanes_widget_special_position,
			R.id.map_ruler_layout)
	}
}
