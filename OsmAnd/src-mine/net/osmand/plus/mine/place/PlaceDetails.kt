package net.osmand.plus.mine.place

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.data.PointDescription
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.other.ShareMenu
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.saved.SavedIn
import net.osmand.plus.mine.saved.SavedList
import net.osmand.plus.mine.saved.SavedPlaces
import net.osmand.plus.mine.saved.savedAddress
import net.osmand.plus.mine.search.OnlinePlaces
import net.osmand.plus.mine.search.streetAddress
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.wikipedia.WikiArticleHelper
import java.util.Locale

/**
 * What stands under the buttons on the sheet of a place, once that is pulled up, as in Google Maps: photos, a few
 * words on the place, its address, hours, website and telephone number, and what it offers.
 *
 * OsmAnd has a row there for every fact that the map knows ("Leisure: Art gallery", "Fee: No"). Those come after
 * "More details", and are not even built before that is tapped: the sheet of a place opens sooner without them.
 */
class PlaceDetails {

	/** The place that the sheet shows, or showed last. */
	private var state: PlaceState? = null

	private var holidays: HolidaysAround? = null

	/** Where it is being found out whose holidays count, for the line with the hours. */
	private var asked: LatLon? = null
	private var told: Told? = null
	private val scope = MainScope()

	/** Called each time the sheet builds what is under its buttons. False for a place that keeps OsmAnd's rows alone, and for a pin that is not saved. */
	fun show(bottom: ViewGroup, menu: MapContextMenu, nightMode: Boolean): Boolean {
		val context = bottom.context
		val wikipedia = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.wikipedia ?: return false
		val latLon = menu.latLon ?: return false
		val saved = savedOf(menu)?.takeIf { it.specialPointType != SpecialPointType.PARKING }
		val place = amenityOf(menu) ?: saved?.let(::standIn) ?: return false
		val name = menu.titleStr.orEmpty()
		// The sheet builds itself anew now and then: what has been loaded and opened stays. A place from online may have
		// more to tell by now
		val state = state?.takeIf { it.latLon == latLon && it.name == name && it.told == toldOf(place) }
			?: PlaceState(context, place, latLon, name, wikipedia, holidaysAround(context))
		state.lists = saved?.let { listsOf(context, it) }.orEmpty()
		state.note = saved?.takeIf { it.isSpecialPoint }?.description?.trim().orEmpty()
		if (state.isEmpty) {
			return false
		}
		this.state = state
		fun address() = addressOf(place, menu).ifEmpty { saved?.let { savedAddress(context, it) }.orEmpty() }
		state.address = address()
		val sheet = PlaceSheet(context, menu, state, nightMode)
		val view = ComposeView(context).apply {
			setContent { MineTheme(nightMode) { PlaceDetailsUi(sheet) } }
		}
		view.addOnAttachStateChangeListener(Watch(view) {
			// By now OsmAnd has found the street as well
			state.address = address()
			state.seen = true
		})
		bottom.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		bottom.addView(sheet.rows, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		sheet.showRows()
		return true
	}

	private fun holidaysAround(context: Context): HolidaysAround =
		holidays ?: HolidaysAround(context.applicationContext as OsmandApplication).also { holidays = it }

	/**
	 * "Closed · Opens 10 am", for the line under a place's name, in the words of its details and of the lists. Null where the map has no
	 * hours that can be read, and where the phone's clock is not the place's.
	 */
	fun hours(menu: MapContextMenu): CharSequence? {
		val context = menu.mapActivity ?: return null
		val place = amenityOf(menu) ?: return null
		val at = menu.latLon ?: return null
		val rules = place.openingHours?.ifBlank { null } ?: return null
		if (!isClockOurs(context.applicationContext as OsmandApplication, at)) {
			return null
		}
		val around = holidaysAround(context)
		val days = around.known(at)
		if (days == null && asked != at) {
			// That is read from a file. The hours show meanwhile, as they are on any other day
			asked = at
			scope.launch {
				withContext(Dispatchers.Default) { around.at(at) }
				asked = null
				if (menu.latLon == at) {
					menu.updateMenuUI()
				}
			}
		}
		// The sheet asks each time it is filled in, and for a place that never closes each hour of a week is looked at
		val minute = System.currentTimeMillis() / DateUtils.MINUTE_IN_MILLIS
		return (told?.takeIf { it.rules == rules && it.days === days && it.minute == minute }
			?: Told(rules, days, minute, PlaceHours.of(rules, days ?: BankHolidays.of(emptyList()), SunTimes(at))?.let { hoursLine(context, openNow(context, it)) })
				.also { told = it }).text
	}

	/** The app is on the screen again. */
	fun onResume() {
		state?.let { it.returns++ }
	}

	/** What was said last of a place's hours. */
	private class Told(val rules: String, val days: BankHolidays?, val minute: Long, val text: CharSequence?)

	/** What is known of the place, by its keys. */
	private fun toldOf(place: Amenity): Set<String> = place.additionalInfoKeys.toSet()

	private fun amenityOf(menu: MapContextMenu): Amenity? {
		val place = menu.`object`
		return place as? Amenity ?: (place as? BaseDetailsObject)?.syntheticAmenity
			?: (place as? FavouritePoint)?.let { menu.menuController?.builder?.amenity ?: placeSavedWith(it) }
	}

	/** A pin or an address that is saved has its lists, what was written about it and where it is on its sheet, as a place has. The map knows no more of it. */
	private fun standIn(point: FavouritePoint): Amenity = Amenity().apply {
		name = point.name
		setLocation(point.latitude, point.longitude)
	}

	/** The saved place that the sheet is of, also if it was not opened as one: a search finds the museum, and not that it is saved. */
	fun savedOf(menu: MapContextMenu): FavouritePoint? = menu.mapActivity?.let { SavedPlaces(it.app).of(menu.`object`, menu.latLon, menu.titleStr.orEmpty()) }

	/** The lists that it is in. Home, work and the parked car are in none. */
	private fun listsOf(context: Context, point: FavouritePoint): List<SavedIn> = SavedPlaces(context.applicationContext as OsmandApplication).listsOf(point)

	/** "221B Baker Street, London NW1 6XE", or the street that OsmAnd found at the place. */
	private fun addressOf(place: Amenity, menu: MapContextMenu): String {
		place.getAdditionalInfo(OnlinePlaces.ADDRESS)?.ifEmpty { null }?.let { return it }
		val found = foundStreet(menu)
		val code = (place.getAdditionalInfo("postcode") ?: place.getAdditionalInfo("addr_postcode"))?.trim().orEmpty()
		return ownAddress(place, found, code) ?: if (code.isEmpty() || found.isEmpty() || code in found) found else "$found $code"
	}

	/**
	 * "10 Downing Street, London": what the map says of the place itself, with the postcode if there is a [code]. Null where it has no number of a
	 * house. The one that OsmAnd [found] is that of the nearest house, which was number 11.
	 */
	private fun ownAddress(place: Amenity, found: String, code: String = ""): String? {
		val street = place.streetName?.trim().orEmpty()
		val number = place.housenumber?.trim().orEmpty()
		if (street.isEmpty() || number.isEmpty()) {
			return null
		}
		val town = place.getCityFromTagGroups(Locale.getDefault().language)?.trim().orEmpty()
			.ifEmpty { found.substringAfterLast(", ", "") }
		return listOf("$number $street", listOf(town, code).filter { it.isNotEmpty() }.joinToString(" "))
			.filter { it.isNotEmpty() }.joinToString(", ")
	}

	/**
	 * The kind of place in the line under its name: nothing where the map has it only for its article, or where nobody knows more of it than an address. OsmAnd calls
	 * a house from online "User defined".
	 */
	fun kind(menu: MapContextMenu): String {
		// A dropped pin without an address is called just that already
		val kind = menu.typeStr.orEmpty().takeUnless { it == menu.titleStr }.orEmpty()
		val place = amenityOf(menu) ?: return kind
		val isUnknown = isJustArticle(place) || place.subType.isNullOrEmpty() && kind == place.type?.translation
		return if (isUnknown && savedOf(menu) == null) "" else kind
	}

	/**
	 * What that line has for a saved place: the sign and the name of its list, and how many more it is in, what the place is, and where. Home and work are in
	 * no list, and have their address there. False for a place that is not saved, and for the parked car: that says since when it stands there.
	 */
	fun showList(line: TextView, menu: MapContextMenu): Boolean {
		// The same line had another place before, if a tap on the map led from that one to this
		line.setCompoundDrawablesRelative(null, null, null, null)
		line.maxLines = Int.MAX_VALUE
		val point = savedOf(menu)?.takeIf { it.specialPointType != SpecialPointType.PARKING } ?: return false
		val context = line.context
		val lists = listsOf(context, point)
		val list = lists.firstOrNull()?.list
		if (list == null && !point.isSpecialPoint) {
			return false
		}
		val place = if (list == null) null else amenityOf(menu)
		val where = place?.let { if (OnlinePlaces.isTown(it)) "" else onlineAddress(it).ifEmpty { streetAddress(it) }.ifEmpty { null } } ?: savedAddress(context, point)
		line.text = listOfNotNull(list?.name?.let { if (lists.size > 1) "$it +${lists.size - 1}" else it }, place?.let(::placeKind), where)
			.filter { it.isNotBlank() }.joinToString(" · ")
		line.maxLines = 1
		line.ellipsize = TextUtils.TruncateAt.END
		val sign = list?.let { PlaceGlyphs.of(context).of(it.icon) }?.asDrawable()?.apply {
			val side = AndroidUtils.dpToPx(context, LIST_SIGN_DP)
			setBounds(0, 0, side, side)
			setTint(list.colour)
		}
		line.setCompoundDrawablesRelative(sign, null, null, null)
		line.compoundDrawablePadding = AndroidUtils.dpToPx(context, LIST_GAP_DP)
		return true
	}

	/**
	 * The street in the line under the name of a place: the one that a place from online came with, the place's own, or the one that OsmAnd
	 * found in the phone's maps. A place whose kind stands there needs no word on a street that is still looked for,
	 * nor on one that was not found: the Sagrada Família was a "Place of worship, No address determined".
	 */
	fun street(menu: MapContextMenu): String {
		val place = menu.`object`
		val online = (place as? Amenity ?: (place as? BaseDetailsObject)?.syntheticAmenity)?.let(::onlineAddress).orEmpty()
		return when {
			online.isNotEmpty() -> online
			menu.typeStr.isNullOrEmpty() -> menu.streetStr.orEmpty()
			else -> foundStreet(menu).let { found -> amenityOf(menu)?.let { ownAddress(it, found) } ?: found }
		}
	}

	/**
	 * Empty while OsmAnd looks for the street at the place, and where it found none: it has a sentence for both. And for a town,
	 * which was a "Town, High Street" by the one that is nearest to its middle.
	 */
	private fun foundStreet(menu: MapContextMenu): String {
		val context = menu.mapActivity ?: return ""
		val place = menu.`object`
		if ((place as? MapObject ?: (place as? BaseDetailsObject)?.syntheticAmenity)?.let { OnlinePlaces.isTown(it) } == true) {
			return ""
		}
		return menu.streetStr.orEmpty().takeIf {
			it != PointDescription.getSearchAddressStr(context) && it != PointDescription.getAddressNotFoundStr(context)
		}.orEmpty()
	}

	/** Tells once that some of the view is on the screen: the sheet builds all it has while only its title shows. */
	private class Watch(private val view: View, private val onSeen: () -> Unit) :
		View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {

		private val part = Rect()
		private val enough = AndroidUtils.dpToPx(view.context, SEEN_DP)
		private var told = false

		override fun onViewAttachedToWindow(v: View) {
			if (!told) {
				view.viewTreeObserver.addOnPreDrawListener(this)
			}
		}

		override fun onViewDetachedFromWindow(v: View) = view.viewTreeObserver.removeOnPreDrawListener(this)

		override fun onPreDraw(): Boolean {
			if (!told && view.height > 0 && view.getGlobalVisibleRect(part) && part.height() >= minOf(enough, view.height)) {
				told = true
				view.post {
					view.viewTreeObserver.removeOnPreDrawListener(this)
					onSeen()
				}
			}
			return true
		}
	}

	private companion object {
		/** More than lies behind the phone's own buttons at the foot of the screen. */
		const val SEEN_DP = 72f
		const val LIST_SIGN_DP = 16f
		const val LIST_GAP_DP = 6f
	}
}

/** The address that a place from online came with, but for the country: that is in its details. Empty for all others. */
internal fun onlineAddress(place: Amenity): String {
	val parts = place.getAdditionalInfo(OnlinePlaces.ADDRESS)?.split(", ").orEmpty()
	return parts.take(if (parts.size > 2) parts.size - 1 else parts.size).joinToString(", ")
}

/** What there is to say about a place, and what of it is open. */
class PlaceState(private val context: Context, val place: Amenity, val latLon: LatLon, val name: String, val wikipedia: Wikipedia,
	private val holidays: HolidaysAround) {

	/** What was known of the place when its sheet was opened. */
	val told: Set<String> = place.additionalInfoKeys.toSet()

	/** The hours as OpenStreetMap writes them, and as the sheet tells them once they are read. */
	val hours = place.openingHours?.trim().orEmpty()
	var week by mutableStateOf<OpenWeek?>(null)
	/** Whether it can be told that the place is open now. */
	val hasOurTime: Boolean = isClockOurs(context.applicationContext as OsmandApplication, latLon)
	var hoursRead by mutableStateOf(hours.isEmpty())
	private var readIn = 0L

	/** How often the app has come back to the screen: whether the place is open may be another matter by then. */
	var returns by mutableIntStateOf(0)

	val facts = placeFacts(context, place)
	val phone = first(place.phone)
	val site = first(place.site)
	var address by mutableStateOf("")
	/** Those that it is saved in, each with what the user wrote about it there. */
	var lists by mutableStateOf(emptyList<SavedIn>())
	/** The same for home and work, which are in none. */
	var note by mutableStateOf("")

	/** The sheet has been pulled up so far that some of this is on the screen. */
	var seen by mutableStateOf(false)
	var article by mutableStateOf(wikipedia.known(place))
	/** Wikipedia has been asked, or need not be. */
	var asked by mutableStateOf(article != null || !wikipedia.knows(place))

	/** The photo that fills the screen. */
	var viewed by mutableStateOf<Int?>(null)
	var weekOpen by mutableStateOf(false)
	/** OsmAnd's rows are open. */
	var more by mutableStateOf(false)

	/** What the place is, in the words of its article, or else in those of the map. */
	val text: String get() = article?.text?.ifEmpty { null } ?: ownText

	// Not Amenity.getDescription, which gives a whole article as a web page where the phone has OsmAnd's Wikipedia maps
	private val ownText: String = Locale.getDefault().language.let { language ->
		(place.getTagContent(Amenity.SHORT_DESCRIPTION, language) ?: place.getTagContent(Amenity.DESCRIPTION, language))
			.orEmpty().trim()
	}

	/** Nothing here that OsmAnd's rows do not say better: a bench, a tree. But if it is saved, that is to be told. */
	val isEmpty: Boolean get() = lists.isEmpty() && note.isEmpty() && asked && article?.isEmpty != false && ownText.isEmpty() && hours.isEmpty() &&
		facts.isEmpty() && phone.isEmpty() && site.isEmpty() && place.streetName.isNullOrBlank() &&
		place.getAdditionalInfo(OnlinePlaces.ADDRESS).isNullOrEmpty()

	/** Away from the screen's thread: a week is some hundred questions to OsmAnd's parser. Not twice in the same minute. */
	suspend fun readHours() {
		val minute = System.currentTimeMillis() / DateUtils.MINUTE_IN_MILLIS
		if (hours.isNotEmpty() && minute != readIn) {
			week = withContext(Dispatchers.Default) { PlaceHours.of(hours, holidays.at(latLon), if (hasOurTime) SunTimes(latLon) else null)?.let { openWeek(context, it) } }
			readIn = minute
			hoursRead = true
		}
	}

	/** Fetches photos and text. Once: what did not come is asked for when the sheet is opened again. */
	suspend fun load() {
		if (!asked) {
			article = wikipedia.articleOn(place, Locale.getDefault().language)
			asked = true
		}
	}

	private fun first(list: String?): String = list?.split(';')?.first()?.trim().orEmpty()
}

/** One sheet with the details of a place, and what a tap on them does. */
class PlaceSheet(private val context: Context, private val menu: MapContextMenu, val state: PlaceState,
	val night: Boolean) {

	/** Where OsmAnd's rows go. */
	val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

	/** The details have become higher or lower. */
	fun onLaidOut() = menu.updateLayout()

	fun toggleRows() {
		state.more = !state.more
		showRows()
		menu.updateLayout()
	}

	fun showRows() {
		if (state.more && rows.childCount == 0) {
			menu.build(rows)
		}
		rows.visibility = if (state.more) View.VISIBLE else View.GONE
	}

	fun openArticle() {
		val address = state.article?.address ?: return
		// OsmAnd's reader, which has the article offline where its Wikipedia maps are on the phone
		menu.mapActivity?.let { WikiArticleHelper.askShowArticle(it, night, state.latLon, address) }
	}

	fun openPage(address: String) =
		AndroidUtils.openUrl(context, Uri.parse(if ("://" in address) address else "https://$address"), night)

	fun call() = dial(context, state.phone)

	/** The place's pin is in sight again. */
	fun showOnMap() = menu.openMenuHalfScreen()

	/** Not on a trip and not while a route is planned: the list would take the map from that. */
	val takesList: Boolean = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.takesList == true

	fun openList(list: SavedList) {
		PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.openList(list.id, night)
	}

	/** Another name for the saved place, and what is to be known about it in that list. */
	fun describe(saved: SavedIn, name: String, note: String) {
		SavedPlaces(context.applicationContext as OsmandApplication).describe(saved.point, name, note)
		menu.mapActivity?.refreshMap()
		menu.update(menu.latLon, saved.point.getPointDescription(context), saved.point)
	}

	fun copy(text: String) = ShareMenu.copyToClipboardWithToast(context, text, false)
}
