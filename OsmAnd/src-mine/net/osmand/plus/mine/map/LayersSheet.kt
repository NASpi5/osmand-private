package net.osmand.plus.mine.map

import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.other.ShareMenu
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.engine.Traffic
import net.osmand.plus.poi.PoiUIFilter
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.transport.TransportLinesMenu
import net.osmand.plus.transport.TransportType
import net.osmand.plus.utils.AndroidUtils

/** What the layers sheet shows. */
class LayersState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var transit by mutableStateOf(false)
	/** Live traffic shows on the engine's map. */
	var traffic by mutableStateOf(false)
	/** The key for it is asked for. */
	var trafficKey by mutableStateOf(false)
	var cycling by mutableStateOf(false)
	/** Bicycle parking shows on the map. */
	var bikeParking by mutableStateOf(false)
	/** The engine's map lies over pictures from above. */
	var satellite by mutableStateOf(false)
	var buildings by mutableStateOf(false)
	/** The new map engine draws the map. */
	var engine by mutableStateOf(false)
	/** How its last movement by hand went: see [MapEngine.lastMove]. */
	var engineMove by mutableStateOf<IntArray?>(null)
	/** There is more to tell of its movements, to copy: see [MapEngine.report]. */
	var engineReport by mutableStateOf(false)
	/** The next trip that starts is driven along its route by itself: see [MapEngine.trial]. */
	var trial by mutableStateOf(false)
}

/** A few map details as tiles, like Google Maps, with OsmAnd's full Configure map one row away. */
class LayersSheet(private val activity: MapActivity, private val openAll: () -> Unit) {

	val state = LayersState()

	private val app = activity.getApp()
	private val settings = app.settings
	private val transport = TransportLinesMenu(app)

	// The sheet draws in a window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { LayersSheetUi(this@LayersSheet) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	fun open(night: Boolean) {
		state.transit = transport.isShowAnyTransport
		state.cycling = app.routeLayersHelper.isCycleRoutesEnabled
		state.bikeParking = app.poiFilters.isPoiFilterSelected(BIKE_PARKING)
		state.buildings = settings.ENABLE_3D_MAP_OBJECTS.get()
		state.engine = MapEngine.isOn(activity)
		state.satellite = state.engine && MapEngine.isSatellite(activity)
		state.traffic = state.engine && Traffic.isOn(activity)
		state.trafficKey = false
		state.engineMove = if (state.engine) MapEngine.lastMove else null
		state.engineReport = state.engine && MapEngine.hasReport
		state.trial = state.engine && MapEngine.trial
		state.night = night
		state.open = true
	}

	fun close() {
		state.open = false
	}

	fun openAllSettings() {
		close()
		openAll()
	}

	/** Lines and stations of rail, Tube, DLR and trams. Buses only if chosen before in OsmAnd's Transport screen. */
	fun setTransit(on: Boolean) {
		val mode = settings.applicationMode
		val chosen = settings.DISPLAYED_TRANSPORT_SETTINGS.getStringsListForProfile(mode)
		if (on && chosen.isNullOrEmpty()) {
			settings.DISPLAYED_TRANSPORT_SETTINGS.setModeValues(mode,
				TRANSIT.map { settings.getCustomRenderBooleanProperty(it.attrName).id })
		}
		transport.toggleTransportLines(activity, on)
		state.transit = on
		MapEngine.detailsChanged()
	}

	/** Live traffic. It needs a key of the owner's own, which is asked for the first time. */
	fun setTraffic(on: Boolean) {
		if (on && !Traffic.hasKey(activity)) {
			state.trafficKey = true
			return
		}
		Traffic.setOn(activity, on)
		state.traffic = on
		MapEngine.trafficChanged()
	}

	val hasTrafficKey: Boolean get() = Traffic.hasKey(activity)

	fun askTrafficKey(ask: Boolean) {
		state.trafficKey = ask
	}

	/** The key as it was typed. Nothing typed takes the key off the phone, and the traffic off the map. */
	fun setTrafficKey(typed: String) {
		Traffic.setKey(activity, typed)
		state.trafficKey = false
		setTraffic(Traffic.hasKey(activity))
	}

	/** Where TomTom gives out keys, in the browser. */
	fun openTrafficSite() {
		AndroidUtils.openUrl(activity, Uri.parse(TRAFFIC_SITE), state.night)
	}

	/** The map of streets, or the same over pictures from above. */
	fun setSatellite(on: Boolean) {
		MapEngine.setSatellite(activity, on)
		state.satellite = on
	}

	fun setCycling(on: Boolean) {
		app.routeLayersHelper.toggleCycleRoutes(on)
		state.cycling = on
		activity.refreshMapComplete()
		MapEngine.detailsChanged()
	}

	/**
	 * Bicycle parking is one of OsmAnd's kinds of places to show on the map (POI overlay): this turns that kind
	 * on and off, and leaves the others as they are chosen in OsmAnd's map settings.
	 */
	fun setBikeParking(on: Boolean) {
		val kind = app.poiFilters.getFilterById(BIKE_PARKING) ?: return
		if (on) {
			app.poiFilters.addSelectedPoiFilter(kind)
		} else {
			app.poiFilters.removeSelectedPoiFilter(kind)
		}
		state.bikeParking = on
		activity.refreshMap()
	}

	/** OsmAnd's own icon of a bicycle parking, which the map shows too. */
	@get:DrawableRes
	val bikeParkingIcon: Int by lazy {
		val name = app.poiTypes.getPoiTypeByKey(BIKE_PARKING_KIND)?.let { RenderingIcons.getIconNameForPoiType(it) }
		val large = if (name == null) 0 else RenderingIcons.getBigIconResourceId(name)
		when {
			large != 0 -> large
			name != null -> RenderingIcons.getResId(name) ?: R.drawable.ic_action_parking_dark
			else -> R.drawable.ic_action_parking_dark
		}
	}

	/** Buildings stand up once the map is tilted. */
	fun setBuildings(on: Boolean) {
		settings.ENABLE_3D_MAP_OBJECTS.set(on)
		state.buildings = on
	}

	/** Which engine draws the map: the new one, or OsmAnd's own. Off again at once if the new one cannot start. */
	fun setEngine(on: Boolean) {
		MapEngine.setOn(activity, on)
		state.engine = MapEngine.isOn(activity)
		state.engineMove = null
		state.engineReport = false
		setTrial(false)
	}

	/**
	 * A trip to watch without leaving the room, for whoever tunes how the map follows one: the next trip that
	 * is started within some minutes drives along its route by itself, and says so.
	 */
	fun setTrial(on: Boolean) {
		MapEngine.trial = on
		state.trial = MapEngine.trial
	}

	/**
	 * How the engine's map moves on this phone goes to the clipboard, for whoever tunes it: the phone, its
	 * screen and the last movements by hand in numbers, and nothing of where the map was.
	 */
	fun copyEngineReport() {
		MapEngine.report { text ->
			// Android 13 and later show what was copied themselves
			if (ShareMenu.copyToClipboard(activity, text) && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
				app.showShortToastMessage(R.string.copied_to_clipboard)
			}
		}
	}

	private companion object {
		val TRANSIT = listOf(TransportType.TRANSPORT_STOPS, TransportType.SUBWAY, TransportType.TRAIN,
			TransportType.LIGHT_RAIL, TransportType.TRAM)

		/** Where TomTom gives out its keys. */
		const val TRAFFIC_SITE = "https://my.tomtom.com/"

		/** OsmAnd's name of the kind of place, and of the choice to show that kind. */
		const val BIKE_PARKING_KIND = "bicycle_parking"
		const val BIKE_PARKING = PoiUIFilter.STD_PREFIX + BIKE_PARKING_KIND
	}
}
