package net.osmand.plus.mine.map

import android.content.Context
import android.view.View
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.QuadRect
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.directions.AskedTime
import net.osmand.plus.mine.directions.AskedWay
import net.osmand.plus.mine.directions.OtherRoutes
import net.osmand.plus.mine.directions.OtherRoutesLayer
import net.osmand.plus.mine.directions.PlannedTimes
import net.osmand.plus.mine.directions.QuickStart
import net.osmand.plus.mine.directions.TimeWindowState
import net.osmand.plus.mine.engine.EnginePlacesLayer
import net.osmand.plus.mine.engine.KnownSigns
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.engine.Traffic
import net.osmand.plus.mine.measure.MeasureLayer
import net.osmand.plus.mine.measure.Measured
import net.osmand.plus.mine.navigation.OldTrip
import net.osmand.plus.mine.navigation.TripLog
import net.osmand.plus.mine.navigation.TripTraffic
import net.osmand.plus.mine.navigation.TripVoice
import net.osmand.plus.mine.parking.ParkingAlarms
import net.osmand.plus.mine.parking.ParkingCard
import net.osmand.plus.mine.parking.ParkingWatch
import net.osmand.plus.mine.notice.TripNotice
import net.osmand.plus.mine.place.WayLink
import net.osmand.plus.mine.place.Wikipedia
import net.osmand.plus.mine.saved.ListSheet
import net.osmand.plus.mine.saved.RemovedPlace
import net.osmand.plus.mine.search.KnownMaps
import net.osmand.plus.mine.search.LastFix
import net.osmand.plus.mine.search.OnlineSources
import net.osmand.plus.mine.search.OwnWay
import net.osmand.plus.mine.search.PinAddress
import net.osmand.plus.mine.search.SearchPage
import net.osmand.plus.mine.search.SearchPinsLayer
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.transit.JourneyTrip
import net.osmand.plus.mine.transit.TransitLayer
import net.osmand.plus.mine.transit.TransitPage
import net.osmand.plus.mine.transit.TransitSheet
import net.osmand.plus.mine.transit.TransitSources
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.plugins.OsmandPlugin
import net.osmand.plus.render.RendererRegistry
import net.osmand.plus.resources.ResourceManager
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.settings.enums.DayNightMode
import net.osmand.plus.views.AnimateDraggingMapThread
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.views.layers.base.OsmandMapLayer
import java.util.function.Consumer

/** Puts our search bar, chips and round buttons on the map in place of OsmAnd's buttons. */
class MapScreenPlugin(app: OsmandApplication) : OsmandPlugin(app) {

	private var screen: MapScreen? = null

	/** The search page of the screen before this one, which went because the phone was turned. */
	internal var keptSearch: SearchPage.Kept? = null

	/** And the page of a line that was looked for. */
	internal var keptLine: TransitSheet.Kept? = null

	/** And the list of saved places over the map. */
	internal var keptList: ListSheet.Kept? = null
	internal var keptOpener: ListOpener? = null

	/** And a place that could still come back to its lists. */
	internal var keptRemoved: RemovedPlace? = null

	/** And the trip that was about to begin. */
	internal var keptStart: QuickStart.Kept? = null

	/** And what somebody measures, with the place that it began at. */
	internal var keptMeasure: Pair<Measured, OpenPlace?>? = null

	/** And which step of a way was looked at. */
	internal var keptStep: Int? = null

	/** And what was asked about the parked car, with what was typed there. */
	internal var keptParking: Pair<Any, ParkingCard>? = null

	/** Pins of the last search. */
	val searchPins = SearchPinsLayer(app)

	/** The TfL journey chosen in the directions sheet. */
	val transitLayer = TransitLayer(app)

	/** Who plans journeys, and who tells what leaves a stop. */
	val transitSources by lazy { TransitSources(app) }

	/** The journey by public transport that somebody is on, with the app on the screen or not. */
	val journeyTrip by lazy { JourneyTrip(app, transitSources) }

	/** Who knows how fast the cars go, for whoever has a key of their own. */
	val tomtom = TomTom(app)

	/** How long the ways by car take with the traffic as it is. */
	val trafficTimes = TrafficTimes(app, tomtom)

	/** The way home, or to work, for the first chip over the map. */
	val ownWay by lazy { OwnWay(app, trafficTimes, LastFix(app)) }

	/** The next turn in the status bar and on the lock screen. */
	val tripNotice by lazy { TripNotice(app, trafficTimes) }

	/** When the trip that is being planned is to be made, and how long its ways take then. */
	val askedTime = AskedTime()
	val timeWindow = TimeWindowState()
	val plannedTimes = PlannedTimes(app, trafficTimes, askedTime)

	/** Who finds a way by road where the phone has no map. */
	val onlineWays = OnlineWays(app)

	/** The ways to go for that trip. */
	val otherRoutes = OtherRoutes(app, trafficTimes, plannedTimes, onlineWays)

	private val otherRoutesLayer = OtherRoutesLayer(app, otherRoutes, trafficTimes)

	/** The traffic ahead on a trip by car, and a faster way. */
	val tripTraffic = TripTraffic(app, trafficTimes, otherRoutes)

	/** How much is said on a trip, and what it was like. */
	val tripVoice = TripVoice(app, registerBooleanPreference("mine_voice_only_warnings", false).makeProfile())
	val tripLog = TripLog(app)

	private val parkedCar = ParkingWatch(app) { screen?.carChanged(it) }

	/** When the scale is on the map. */
	val scaleWish = ScaleWish(app)

	/** Whether a trip that is on when the map comes back goes on by itself, and one that does not. */
	val oldTrip = OldTrip(app)

	/** Photos of places and what they are. */
	val wikipedia = Wikipedia(app)

	/** What people look for most by its name, and on the map. */
	val knownMaps = KnownMaps(app, KnownSigns(app))

	/** Whom the search asks online. */
	val onlineSources = OnlineSources(app)
	private val pinAddress = PinAddress(app, onlineSources)

	/** The key that the traffic on the map was last asked for with, as far as that has been told. */
	private var keyOnMap = tomtom.held

	private val enginePlaces = EnginePlacesLayer(app)
	private val measureLayer = MeasureLayer(app) { screen?.measurePage }

	private val frameRequests = FrameRequests(app)

	private val symbolUpdates = SymbolUpdates(app)

	init {
		// Glide over longer jumps instead of cutting, and refresh overlays at 120 Hz during animations.
		// A swipe's glide is mine.map.Glide, in AnimateDraggingMapThread
		AnimateDraggingMapThread.ZOOM_DIFF_SKIP_ANIMATION = 4
		AnimateDraggingMapThread.DEFAULT_SLEEP_TO_REDRAW = 8
		// Only the defaults: a style or a map theme picked for a profile stays
		app.settings.RENDERER.setDefaultValue(RendererRegistry.MINE_RENDER)
		darkenWithPhone()
		clearBarsOnTap()
		Traffic.tomtom = tomtom
		Traffic.times = trafficTimes
		tomtom.onChange = {
			if (keyOnMap !== tomtom.held) {
				keyOnMap = tomtom.held
				MapEngine.trafficChanged()
			}
			trafficTimes.refresh()
			plannedTimes.refresh()
			screen?.routesChanged()
		}
		plannedTimes.onChange = { otherRoutes.timesChanged() }
		otherRoutes.onChange = { screen?.routesChanged() }
		otherRoutesLayer.taps = { screen?.routeTaps }
		app.resourceManager.addResourceListener(object : ResourceManager.ResourceListener {
			// On the thread that has fetched a map
			override fun onMapsIndexed() {
				app.runInUIThread { screen?.mapsChanged() }
			}
		})
		// Google Maps has no countries in green for the maps that are on the phone. OsmAnd has them on, and its
		// menu of the map's settings can turn them on again
		override(app.settings.SHOW_BORDERS_OF_DOWNLOADED_MAPS, false)
		// The place of the phone is the same disc whatever one travels by. OsmAnd has a larger one for a car and a ring for a bicycle
		app.settings.LOCATION_ICON.setDefaultValues(null)
		tellNothingOfPhone()
		// The phone has forgotten them if it was started anew
		ParkingAlarms(app).renew()
		app.favoritesHelper.addListener(parkedCar)
	}

	/**
	 * OsmAnd gives each phone a number that goes along with what it asks its server, unless somebody finds the setting for that, and
	 * asks on some day whether it may report how it is used. Neither here: its settings can still turn both on.
	 */
	private fun tellNothingOfPhone() {
		override(app.settings.SEND_UNIQUE_USER_IDENTIFIER, false)
		override(app.settings.SEND_ANONYMOUS_DATA_REQUEST_PROCESSED, true)
	}

	/**
	 * A tap on a spot of the map with nothing on it clears the bars and buttons away, and the next tap brings
	 * them back, as in Google Maps. OsmAnd has this as its "fullscreen mode", off unless a profile turns it on,
	 * and hides the phone's own bar at the foot with it; here it is on and that bar stays, unless a profile
	 * says otherwise. Not on a trip, where OsmAnd leaves the screen as it is.
	 */
	private fun clearBarsOnTap() {
		override(app.settings.MAP_EMPTY_STATE_ALLOWED, true)
		override(app.settings.FULLSCREEN_HIDE_NAVIGATION_BAR, false)
	}

	/** Another default than OsmAnd's for one of its switches: what somebody has set stays. */
	private fun override(preference: OsmandPreference<Boolean>, value: Boolean) {
		preference.overrideDefaultValue(value)
		// OsmAnd may have read it by now, and would go on with the old default
		if (!preference.isSet && preference.get() != value) {
			preference.resetToDefault()
		}
	}

	/** The map turns dark with the phone, as in Google Maps. OsmAnd keeps it light, or goes by the sun. */
	private fun darkenWithPhone() {
		val mapTheme = app.settings.DAYNIGHT_MODE
		mapTheme.setDefaultValues(null)
		mapTheme.setDefaultValue(DayNightMode.APP_THEME)
		// OsmAnd has read it by now, and would go on showing the old default in its menu
		val mode = app.settings.applicationMode
		if (!mapTheme.isSetForMode(mode)) {
			mapTheme.resetModeToDefault(mode)
		}
	}

	override fun getId(): String = "mine.map_screen"

	override fun getName(): String = app.getString(R.string.mine_map_screen)

	override fun getDescription(linksEnabled: Boolean): CharSequence =
		app.getString(R.string.mine_map_screen_desc)

	override fun isEnableByDefault(): Boolean = true

	override fun registerLayers(context: Context, mapActivity: MapActivity?) =
		updateLayers(context, mapActivity)

	override fun mapActivityCreate(activity: MapActivity) {
		requestFastestRefreshRate(activity)
		// OsmAnd asks once, over the first route, whether to keep speed camera alerts. They are legal in the
		// UK, so keep them without asking. Uninstalling them stays possible in OsmAnd's settings
		app.settings.SPEED_CAMERAS_ALERT_SHOWED.set(true)
		attach(activity)
	}

	override fun updateLayers(context: Context, mapActivity: MapActivity?) {
		showLayer(searchPins, SEARCH_PINS_Z_ORDER)
		showLayer(transitLayer, TRANSIT_Z_ORDER)
		showLayer(otherRoutesLayer, OTHER_ROUTES_Z_ORDER)
		if (isActive) otherRoutes.attach() else otherRoutes.detach()
		if (isActive) tripTraffic.attach() else tripTraffic.detach()
		if (isActive) tripLog.attach() else tripLog.detach()
		showLayer(enginePlaces, ENGINE_PLACES_Z_ORDER)
		showLayer(measureLayer, MEASURE_Z_ORDER)
		showLayer(frameRequests, FRAME_REQUESTS_Z_ORDER)
		showLayer(symbolUpdates, SYMBOL_UPDATES_Z_ORDER)
		// Covers the plugin being turned on while the map is already open
		if (isActive && mapActivity?.findViewById<View>(R.id.map_hud_container) != null) {
			attach(mapActivity)
		}
	}

	private fun showLayer(layer: OsmandMapLayer, zOrder: Float) {
		val mapView = app.osmandMap.mapView
		if (isActive && !mapView.isLayerExists(layer)) {
			mapView.addLayer(layer, zOrder)
		} else if (!isActive && mapView.isLayerExists(layer)) {
			mapView.removeLayer(layer)
		}
	}

	override fun mapActivityResume(activity: MapActivity) {
		trafficTimes.refresh()
		screen?.takeIf { it.activity === activity }?.onResume()
	}

	override fun mapActivityPause(activity: MapActivity) = oldTrip.onLeave()

	override fun mapActivityDestroy(activity: MapActivity) {
		if (screen?.activity === activity) {
			screen?.detach()
			screen = null
		}
	}

	/** Directions to the place whose sheet is open, by what [open] does. Its sheet is there again when they are left. */
	fun openDirectionsTo(menu: MapContextMenu, open: () -> Unit) {
		val screen = screen.takeIf { isActive } ?: return open()
		screen.openDirectionsTo(menu, open)
	}

	/** A place is about to be shown. True if it has to wait until the directions that are open have made room for it. */
	fun makeRoomForPlace(activity: MapActivity): Boolean = screen?.takeIf { it.activity === activity }?.makeRoomForPlace() == true

	/** A finger looks for a place on the map of the directions. Of several under it the one on top is meant: a list of them would be there in place of the directions. */
	val isOpeningBeside: Boolean get() = screen?.takeIf { isActive }?.isOpeningBeside == true

	/** Called before OsmAnd's layer opens the place under a finger: directions that are open make way for its sheet. */
	fun makeWayForPlace() {
		screen?.takeIf { isActive }?.makeWayForPlace()
	}

	/** Called when the place that was open is closed, in whatever way: back to the directions that it was opened from. */
	fun placeClosed(activity: MapActivity) {
		screen?.takeIf { isActive && it.activity === activity }?.placeClosed()
	}

	/** The way that a link asks for, until the map is on the screen, which opens it. The map may have been there first, where the link had to start the app. */
	var linkedWay: WayLink? = null
		set(way) {
			field = way
			if (way != null && app.settings.MAP_ACTIVITY_ENABLED) {
				screen?.openLinkedWay()
			}
		}

	/** A place that a link or another app has handed over is about to be shown: what OsmAnd has open over the map makes way for it. */
	var isPlaceHandedOver = false

	/** Something else is about to have the map: see [MapScreen.clearPages]. */
	fun clearPages(activity: MapActivity) {
		screen?.takeIf { it.activity === activity }?.clearPages()
	}

	/** The notice of the parked car was tapped, until its sheet is there. The saved places may have to be read before that, and the phone can be turned meanwhile. */
	var isCarAsked = false

	/** Directions from where the phone is, while somebody is asked whether the app may know that. */
	var waitingWay: AskedWay? = null

	/** The track that a link has the app load, while somebody is asked about it. */
	val linkedTrack = LinkedTrack(app)

	/** Words that another app has handed over are looked for on our own search page: see [MapScreen.searchFor]. */
	fun searchFor(activity: MapActivity, words: String, at: LatLon?): Boolean {
		val screen = screen?.takeIf { isActive && it.activity === activity } ?: return false
		screen.searchFor(words, at)
		return true
	}

	/** Back from OsmAnd's screen for a spot under a pin. That outlives a turn of the phone, and the search page that asked for it does not. */
	internal fun spotChosen(activity: MapActivity, kept: SearchPage.Kept, spot: LatLon?) {
		screen?.takeIf { it.activity === activity }?.spotChosen(kept, spot)
	}

	/** It is there also for whoever asks OsmAnd for a search. */
	fun openSearch(activity: MapActivity): Boolean {
		val screen = screen?.takeIf { isActive && it.activity === activity } ?: return false
		screen.showSearch()
		return true
	}

	/** "Start" on the sheet of a place: the trip there begins with that one tap. */
	fun canStartTo(menu: MapContextMenu): Boolean = isActive && screen?.canStartTo(menu) == true
	fun isStartingTo(menu: MapContextMenu): Boolean = screen?.isStartingTo(menu) == true

	fun startTo(menu: MapContextMenu) {
		screen?.startTo(menu)
	}

	/** The car stands where the phone is, and its sheet has the place of the one that was open. */
	fun parkHere(menu: MapContextMenu) {
		screen?.parkHere(menu)
	}

	/** The car is no longer where it was. */
	fun forgetCar() {
		screen?.forgetCar()
	}

	/** The car stands at a pin on the map. */
	fun parkAt(at: LatLon) {
		screen?.park(at)
	}

	/** The address of a pin from online, where the maps on the phone have none. False if nobody is asked. */
	fun askForAddress(at: LatLon, onFound: Consumer<String>): Boolean = isActive && pinAddress.ask(at, onFound)

	/** Whether the map has the room to measure on it: a route that is planned or followed needs it. */
	val canMeasure: Boolean get() = isActive && screen?.takesList == true

	/** From the place whose sheet is open. */
	fun measureFrom(menu: MapContextMenu) {
		screen?.measureFrom(menu)
	}

	/** Nobody has said yet where home is, and it is sure where the phone is: a grey dot can be the place of yesterday. */
	val canBeHome: Boolean
		get() = isActive && app.locationProvider.lastKnownLocation != null
			&& app.favoritesHelper.let { it.isFavoritesLoaded && it.getSpecialPoint(SpecialPointType.HOME) == null }

	fun setHome(menu: MapContextMenu) {
		screen?.setHome(menu)
	}

	/** Where the open sheet of a place goes back to before it closes: one that came half up does not go down first. */
	val sheetRestState: Int get() = screen?.sheetRestState ?: MenuState.HEADER_ONLY

	/** There is more on the open sheet of a place than when it came: it goes half up. */
	fun raiseSheet() {
		screen?.raiseSheet()
	}

	/** Where the tip of a place's pin goes when its sheet reaches up to [edge], or [otherwise]. */
	fun pinOver(edge: Int, otherwise: Int): Int = screen?.takeIf { isActive }?.pinOver(edge) ?: otherwise

	override fun handleRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
		if (requestCode == OsmAndLocationProvider.REQUEST_LOCATION_PERMISSION) {
			screen?.onLocationAllowed(OsmAndLocationProvider.isLocationPermissionAvailable(app))
		}
	}

	override fun newRouteIsCalculated(newRoute: Boolean) {
		screen?.routeFound()
	}

	/** Called each time the [sheet] of a place is filled in: how long it takes to get there. */
	fun showPlaceTime(sheet: View, menu: MapContextMenu, night: Boolean) {
		screen?.takeIf { isActive }?.showPlaceTime(sheet, menu, night)
	}

	/** Whether the place whose sheet is open is a stop on the way before all else: of a trip, or of a route that is planned. */
	fun takesStop(menu: MapContextMenu): Boolean =
		menu.latLon?.let { screen?.takeIf { isActive }?.takesStop(it, nameOf(menu)) } == true

	/** It is to be one. */
	fun addStop(menu: MapContextMenu) {
		val at = menu.latLon ?: return
		screen?.addStop(at, PointDescription(menu.pointDescription?.type ?: PointDescription.POINT_TYPE_LOCATION, nameOf(menu)))
	}

	private fun nameOf(menu: MapContextMenu): String = menu.titleStr.orEmpty().ifBlank { menu.pointDescription?.name.orEmpty() }

	/** True while our own panels show the route: OsmAnd's widgets stay away then. */
	val isNavigating: Boolean get() = screen?.isNavigating == true

	/** Each new place of the phone, with the app on the screen or not. */
	override fun updateLocation(location: Location?) {
		tripLog.onFix(location)
		oldTrip.onFix(location)
	}

	/** OsmAnd is about to say when to turn: not if the voice is to do no more than warn. */
	val saysTurns: Boolean get() = !isActive || tripVoice.saysTurns

	/** A trip has come to its end. False if OsmAnd's page about it is to open. */
	fun showArrival(activity: MapActivity): Boolean = screen?.takeIf { it.activity === activity }?.showArrival() == true

	/** The ways to go for OsmAnd's directions sheet, in place of its card; null on a trip along a track. */
	fun routeCard(activity: MapActivity, night: Boolean): BaseCard? =
		screen?.takeIf { it.activity === activity }?.routeCard(night)

	/** What the directions sheet is to fit into the map above it whatever it is about: a step of the way, or where the phone is. */
	fun directionsPart(): QuadRect? = screen?.directionsPart

	/** What the directions sheet is to fit into the map above it, where OsmAnd fits the [route]: all the ways to go. */
	fun routeRect(route: QuadRect): QuadRect = screen?.routeRect(route) ?: route

	/**
	 * Our tabs in OsmAnd's directions [sheet], by car, bicycle and so on, and the start and the destination in a
	 * card over the map; false if OsmAnd is to show its own.
	 */
	fun showDirections(activity: MapActivity, sheet: View, night: Boolean, onChoose: Consumer<ApplicationMode>): Boolean {
		val screen = screen?.takeIf { it.activity === activity } ?: return false
		screen.showDirections(sheet, night, onChoose)
		return true
	}

	/** OsmAnd has chosen the [cards] for its directions sheet: a way to go is told on the sheet itself. */
	fun showCards(activity: MapActivity, cards: List<BaseCard>) {
		screen?.takeIf { it.activity === activity }?.showCards(cards)
	}

	/**
	 * OsmAnd is about to fit [part] of the map in above its directions sheet: into [width] by [height] pixels, from [top] on. True
	 * if the map shows it so already, or is on its way there.
	 */
	fun isFitted(activity: MapActivity, part: QuadRect, width: Int, height: Int, top: Int): Boolean =
		screen?.takeIf { it.activity === activity }?.isFitted(part, width, height, top) == true

	/** A sheet of OsmAnd's is about to open. True if it comes by the [SheetGlide] that it asks for next: OsmAnd is not to slide it in. */
	fun isSheetComing(activity: MapActivity): Boolean =
		screen?.takeIf { isActive && it.activity === activity }?.sheetSwap?.isComing() == true

	/** What takes that [sheet] to its place, see [SheetGlide]. */
	fun sheetGlide(activity: MapActivity, sheet: View, top: View, foot: View?, contents: IntArray, isNew: Boolean, end: SheetGlide.End, step: Runnable?): SheetGlide? =
		screen?.takeIf { isActive && it.activity === activity }?.sheetSwap?.let { SheetGlide(it, sheet, top, foot, contents, isNew, end, step) }

	/** How much of the map's top that card lies over, in pixels; 0 where OsmAnd's sheet has these rows itself. */
	fun directionsTop(): Int = screen?.directionsTop ?: 0

	/** Where a bus or a train goes, or all that leaves a stop next: over the sheet of the place that it was tapped on. */
	fun openTransit(page: TransitPage, night: Boolean) {
		screen?.takeIf { isActive }?.openTransit(page, night)
	}

	/** All of a line of London, by what TfL calls it. [around]: where one looks at it from. False if there is none of that name. */
	fun openLine(id: String, around: LatLon, night: Boolean): Boolean = screen?.takeIf { isActive }?.openLine(id, around, night) == true

	/** Opens one of the lists of saved places over the map, by OsmAnd's name for its group, from the sheet of a place in it. */
	fun openList(id: String, night: Boolean) {
		screen?.takeIf { isActive }?.openList(id, night)
	}

	/** Whether the map has the room for that. */
	val takesList: Boolean get() = screen?.takesList == true

	/** Asks for the key that National Rail tells of its trains for. */
	fun askRailKey() {
		screen?.takeIf { isActive }?.askRailKey()
	}

	/** Asks for the key that TomTom tells of the traffic for. */
	fun askTrafficKey() {
		screen?.takeIf { isActive }?.askTrafficKey()
	}

	/** Such a page lies over the sheet of a place, and has the map. */
	val isPlaceCovered: Boolean get() = screen?.isPlaceCovered == true

	/** Journeys with their times for OsmAnd's directions sheet in public transport mode; null while the map screen is not up. */
	fun transitCard(activity: MapActivity, night: Boolean): BaseCard? =
		screen?.takeIf { it.activity === activity }?.transitCard(night)

	/** Whether that card is all there is. If not, it only offers to look online, and what OsmAnd finds on the phone comes under it. */
	fun plansTransit(): Boolean = screen?.plansTransit == true

	/** Whether the journeys between these places are ours to find: OsmAnd's own search is not needed then. */
	fun plansTransit(from: LatLon, to: LatLon): Boolean = screen?.plansTransit(from, to) == true

	/** Where the TfL journey on the map is, for the directions sheet to fit the map to it. */
	fun transitRect(): QuadRect? = screen?.transitRect()

	/** The directions sheet's "Show on map" in public transport mode; false when there is no TfL journey. */
	fun showTransitOnMap(activity: MapActivity): Boolean =
		screen?.takeIf { it.activity === activity }?.showTransitOnMap() ?: false

	/**
	 * OsmAnd's directions ask where a route starts, ends or stops (or where home or work is). Our search page
	 * finds the place, as Google Maps' does; OsmAnd has a sheet of choices for that, which leads to its own
	 * search page. False if the map screen is not up: OsmAnd's sheet then.
	 */
	fun choosePoint(activity: MapActivity, point: PointType): Boolean {
		val screen = screen?.takeIf { it.activity === activity } ?: return false
		if (point == PointType.PARKING) {
			return false
		}
		screen.choosePoint(point)
		return true
	}

	/** The Save button on the sheet of a place: our lists. False if OsmAnd's form is to open instead. */
	fun savePlace(menu: MapContextMenu, night: Boolean): Boolean = screen?.savePlace(menu, night) == true

	/** True if the map screen has its own version of this OsmAnd button right now. */
	fun replaces(button: MapButton): Boolean = screen?.replaces(button) == true

	/** Android may run a map at 60 Hz on a 120 Hz screen unless the window asks for more. */
	private fun requestFastestRefreshRate(activity: MapActivity) {
		if (app.settings.BATTERY_SAVING_MODE.get()) {
			return
		}
		@Suppress("DEPRECATION")
		val display = activity.windowManager.defaultDisplay
		val current = display.mode
		val fastest = display.supportedModes
			.filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
			.maxByOrNull { it.refreshRate } ?: return
		activity.window.attributes = activity.window.attributes.apply {
			preferredDisplayModeId = fastest.modeId
		}
	}

	private fun attach(activity: MapActivity) {
		if (screen?.activity !== activity) {
			screen?.detach()
			screen = MapScreen(activity, this).also { it.attach() }
		}
	}

	private companion object {
		// Above favourites and stops, below the context menu's own pin
		const val SEARCH_PINS_Z_ORDER = 7.2f
		// Just above OsmAnd's route line
		const val TRANSIT_Z_ORDER = 1.1f
		// Above OsmAnd's context menu layer, which would take the taps. The lines themselves lie under the route
		const val OTHER_ROUTES_Z_ORDER = 8.1f
		// Draws nothing. After every layer that knows of things on the map: it speaks when none of them does
		const val ENGINE_PLACES_Z_ORDER = 8.05f
		// Draws nothing. Before all others: while somebody measures, a tap opens nothing
		const val MEASURE_Z_ORDER = 8.2f
		// These two draw nothing
		const val FRAME_REQUESTS_Z_ORDER = 0.05f
		const val SYMBOL_UPDATES_Z_ORDER = 0.06f
	}
}
