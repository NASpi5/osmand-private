package net.osmand.plus.mine.saved

import android.content.Context
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import net.osmand.NativeLibrary.RenderedObject
import net.osmand.data.Amenity
import net.osmand.data.BackgroundType
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.osm.MapPoiTypes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.place.placeSavedWith
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.plus.myplaces.favorites.SaveOption
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.views.layers.PlaceDetailsObject
import net.osmand.shared.favorites.FavoriteFolderPath
import net.osmand.util.MapUtils
import java.text.Collator
import kotlin.math.abs

/**
 * One of the lists places are saved in. [id]: the name of its group among OsmAnd's favourites. [icon]: the name of
 * the sign that its places get on the map. [isOwn]: it was made on the phone, so it can have another name, or go.
 */
class SavedList(val id: String, val name: String, val icon: String, @ColorInt val colour: Int, val isShown: Boolean,
	val isOwn: Boolean, val points: List<FavouritePoint>)

/** A place in one of its lists. [point]: OsmAnd's favourite for it there, with what was written about it for that list. */
class SavedIn(val list: SavedList, val point: FavouritePoint) {
	val note: String = point.description.orEmpty().trim()
}

/** What was removed last and can come back: a place out of one of its lists, or out of several. [from]: that one. Null for several, and for home and work, which are in none. */
class RemovedPlace(val points: List<FavouritePoint>, val from: SavedList?) {

	/** "Removed from Want to go". */
	fun says(context: Context): String = when {
		from != null -> context.getString(R.string.mine_removed_from, from.name)
		points.size > 1 -> context.resources.getQuantityString(R.plurals.mine_removed_from_lists, points.size, points.size)
		else -> context.getString(R.string.mine_saved_removed)
	}
}

/**
 * The lists of saved places and what can be done with them. They are OsmAnd's favourites and their groups, so
 * its own screens, its backup and its search have them too. Three lists are always there, as in Google Maps:
 * OsmAnd hears of one with the first place in it. A place can be in several: each has a favourite for it, with the colour and the sign of the list.
 */
class SavedPlaces(private val app: OsmandApplication) {

	/** The lists that are always there. [id]: OsmAnd's group; the one without a name is its own Favourites. */
	private enum class Standing(val id: String, @StringRes val titleId: Int, val icon: String, val colour: Int) {
		FAVOURITES("", R.string.mine_list_favourites, "special_heart", 0xFFDB3A6B.toInt()),
		WANT_TO_GO("Want to go", R.string.mine_list_want_to_go, "special_flag_start", 0xFF23893F.toInt()),
		STARRED("Starred places", R.string.mine_list_starred, "special_star", SavedSign.STAR)
	}

	private val favourites: FavouritesHelper get() = app.favoritesHelper

	/** Whether saved places are on the map at all. Each list has its own say besides, see [show], and keeps it meanwhile. */
	var areShown: Boolean
		get() = app.settings.SHOW_FAVORITES.get()
		set(shown) = ApplicationMode.allPossibleValues().forEach { app.settings.SHOW_FAVORITES.setModeValue(it, shown) }

	/** All of them, the three first, then the others by name. Home, work and the parked car are in none. */
	fun lists(): List<SavedList> {
		val groups = favourites.favoriteGroups.filterNot { it.isPersonal }
		val standing = Standing.entries.map { list ->
			val group = groups.find { it.name == list.id }
			SavedList(list.id, app.getString(list.titleId), list.icon, opaque(group?.color ?: 0, list.colour),
				group?.isVisible != false, false, group?.points.orEmpty().toList())
		}
		val collator = Collator.getInstance()
		return standing + groups.filter { group -> Standing.entries.none { it.id == group.name } }
			.map { group ->
				SavedList(group.name, group.getDisplayName(app), group.iconName?.ifEmpty { null } ?: OWN_ICON,
					opaque(group.color, OWN_COLOURS.first()), group.isVisible, true, group.points.toList())
			}
			.sortedWith { one, other -> collator.compare(one.name, other.name) }
	}

	/** OsmAnd's groups in the order of [lists], and after them that of home, work and the parked car. On the map a place in several has the sign of the first. */
	val groups: List<FavoriteGroup>
		get() {
			val order = lists().withIndex().associate { (at, list) -> list.id to at }
			return favourites.favoriteGroups.sortedBy { order[it.name] ?: Int.MAX_VALUE }
		}

	/**
	 * Saves a place in a list. [thing]: what the map knows of it, a café or a building for instance, so that
	 * its opening hours and the like stay with it. Null if OsmAnd does not take it.
	 */
	fun save(name: String, at: LatLon, address: String, thing: Any?, list: SavedList): FavouritePoint? {
		val group = group(list)
		val point = FavouritePoint(at.latitude, at.longitude, group.getUniquePointName(name), group.name)
		point.description = ""
		// Without one OsmAnd looks the address up
		if (address.isNotBlank() && address != name) {
			point.address = address
		}
		dress(point, list, group)
		val amenity = thing as? Amenity ?: (thing as? BaseDetailsObject)?.syntheticAmenity
		if (amenity != null) {
			point.amenityOriginName = amenity.toStringEn()
			point.amenityExtensions = amenity.getAmenityExtensions(app.poiTypes, true, true, app.language)
		} else if (thing is RenderedObject) {
			point.amenityOriginName = thing.toStringEn()
		}
		return point.takeIf { favourites.addFavourite(it) }
	}

	/** A saved place in one more list. What was written about it for another is not for this one. */
	fun copy(point: FavouritePoint, list: SavedList): FavouritePoint? {
		val group = group(list)
		val copy = FavouritePoint(point.latitude, point.longitude, freeName(point, point.name, group.points), group.name, point.altitude, 0)
		copy.description = ""
		copy.address = point.address
		dress(copy, list, group)
		copy.amenityOriginName = point.amenityOriginName
		copy.amenityExtensions = HashMap(point.amenityExtensions)
		return copy.takeIf { favourites.addFavourite(it) }
	}

	private fun dress(point: FavouritePoint, list: SavedList, group: FavoriteGroup) {
		point.color = list.colour
		point.setIconIdFromName(list.icon)
		point.backgroundType = group.backgroundType
	}

	/** The lists that a saved place is in, in their order. Home, work and the parked car are in none. */
	fun listsOf(point: FavouritePoint): List<SavedIn> = if (point.isSpecialPoint) emptyList() else lists().mapNotNull { list ->
		(if (list.id == point.category) point else list.points.find { isSame(point, it) })?.let { SavedIn(list, it) }
	}

	/** Each of the favourites that OsmAnd has for one place: one for each of its lists. Home, work and the parked car have just the one. */
	fun pointsOf(point: FavouritePoint): List<FavouritePoint> = listsOf(point).map { it.point }.ifEmpty { listOf(point) }

	/** Two favourites for one place: at the very spot, and saved from the same thing on the map, or a mere spot under the same name. */
	private fun isSame(point: FavouritePoint, other: FavouritePoint): Boolean {
		val origin = point.amenityOriginName.orEmpty()
		return isAt(point, other) && origin == other.amenityOriginName.orEmpty()
				&& (origin.isNotEmpty() || plainName(point).equals(plainName(other), ignoreCase = true))
	}

	private fun isAt(point: FavouritePoint, other: FavouritePoint): Boolean =
		abs(point.latitude - other.latitude) < SPOT_DEGREES && abs(point.longitude - other.longitude) < SPOT_DEGREES

	/**
	 * The saved place that a sheet is of: its [thing] itself, or the one that was saved from there, in whichever list and shown on the map or not. A place
	 * that was looked for, or tapped among the map's own, is none by itself, and neither is an address or a pin: that is known by what its sheet calls it,
	 * its [title], and by where it is.
	 */
	fun of(thing: Any?, at: LatLon?, title: String): FavouritePoint? {
		savedIn(thing)?.let { return it }
		val place = thing as? Amenity ?: (thing as? BaseDetailsObject)?.syntheticAmenity
		if (place == null) {
			val spot = at.takeIf { thing !is LatLon } ?: return null
			return (if (thing == null) null else nearest(spot, SAME_SPOT_METRES) { it.name.equals(title, ignoreCase = true) })
				// It may have another name by now, or never had one
				?: nearest(spot, SAME_PIN_METRES) { it.amenityOriginName.isNullOrEmpty() }
		}
		val name = place.name.orEmpty()
		val spot = place.location ?: return null
		// Two benches stand side by side, and the stops of a bus on both sides of the road
		if (name.isEmpty() || place.type?.keyName == TRANSPORT) {
			val origin = place.toStringEn()
			return nearest(spot, SAME_SPOT_METRES) { it.amenityOriginName == origin }
		}
		// But the museum is somewhere else in its building with each source, which may also have its name in another language
		val origin = "${Amenity.ORIGIN_PREFIX}:${place.getEnName(true)}: "
		return nearest(spot, SAME_PLACE_METRES) {
			(it.amenityOriginName.orEmpty().startsWith(origin) || it.name.equals(name, ignoreCase = true)) && !isOther(place, it)
		}
	}

	private fun nearest(at: LatLon, within: Double, isIt: (FavouritePoint) -> Boolean): FavouritePoint? = favourites.favouritePoints.asSequence()
		.filter { !it.isSpecialPoint && abs(it.latitude - at.latitude) < NEAR_DEGREES && isIt(it) }
		.map { it to MapUtils.getDistance(at, it.latitude, it.longitude) }
		.filter { (_, metres) -> metres < within }
		.minByOrNull { (_, metres) -> metres }?.first

	/** What is [saved] near a [place] of the same name, and is not that: the station beside the pub, the cash machine of the bank, the next café of a chain. */
	private fun isOther(place: Amenity, saved: FavouritePoint): Boolean {
		val other = placeSavedWith(saved) ?: return false
		fun isOne(test: (Amenity) -> Boolean): Boolean = test(place) != test(other)
		fun differ(of: (Amenity) -> String?): Boolean = of(place).orEmpty().let { one -> of(other).orEmpty().let { one.isNotEmpty() && it.isNotEmpty() && one != it } }
		// Not every source knows of what kind a place is
		val isKnown = listOf(place, other).none { it.type == null || it.type.keyName in VAGUE_TYPES }
		return isKnown && isOne { it.type.keyName == TRANSPORT } || isOne { it.subType == CASH_MACHINE } || differ { it.wikidata }
				|| differ { if (it.housenumber.isNullOrEmpty() || it.streetName.isNullOrEmpty()) null else "${it.housenumber} ${it.streetName}" }
	}

	/** To another list, and to its colour and sign too, unless the place was given its own. */
	fun move(point: FavouritePoint, list: SavedList) {
		if (point.category == list.id) {
			return
		}
		val from = lists().find { it.id == point.category }
		val group = group(list)
		if (point.color == 0 || opaque(point.color, 0) == from?.colour) {
			point.color = list.colour
		}
		if (point.iconId == 0 || point.iconName == from?.icon) {
			point.setIconIdFromName(list.icon)
		}
		favourites.editFavouritesGroup(listOf(point), group.name)
	}

	fun remove(point: FavouritePoint) {
		favourites.deleteFavourite(point)
	}

	/**
	 * Puts a removed place back where it was, and tells which favourite that is now. It may have been saved in that list anew meanwhile: then what was written about it before is there again,
	 * with what is written there now. Or another place has its name there.
	 */
	fun restore(point: FavouritePoint): FavouritePoint {
		if (favourites.addFavourite(point)) {
			return point
		}
		val group = favourites.getGroup(point) ?: return point
		val there = group.points.find { isSame(it, point) }
		if (there != null) {
			val notes = listOf(point.description, there.description).filter { !it.isNullOrBlank() }.distinct()
			write(there, there.name, notes.joinToString("\n"), there.address)
			return there
		}
		point.name = freeName(point, point.name, group.points)
		favourites.addFavourite(point)
		return point
	}

	/**
	 * The favourite that a [copy] stands for, as the history makes one of a place that was looked for: it has the name, the spot and the list of then. It may be in another list by
	 * now, or have another name. Null if the place is saved no more.
	 */
	fun storedFor(copy: FavouritePoint): FavouritePoint? {
		val there = favourites.favouritePoints.filter { it === copy || isAt(it, copy) }
		val list = FavoriteGroup.convertDisplayNameToGroupIdName(app, copy.category.orEmpty())
		val named = there.filter { copy.name == it.name || copy.name == it.getDisplayName(app) }
		return there.find { it === copy } ?: named.find { it.category == list } ?: named.firstOrNull() ?: there.firstOrNull()
	}

	/** It is somewhere else now, for all of its lists. */
	fun moveTo(point: FavouritePoint, at: LatLon) = pointsOf(point).forEach {
		favourites.editFavourite(it, at.latitude, at.longitude)
		favourites.lookupAddress(it)
	}

	/** Another name for a place, which it has in all of its lists then, and a note on it for this one. */
	fun describe(point: FavouritePoint, name: String, note: String) {
		describeOthers(point, name, point.address)
		write(point, name, note, point.address)
	}

	/** A place gets another name or address: the same for it in its other lists, as long as [point] has the old ones. What was written about it stays. */
	fun describeOthers(point: FavouritePoint, name: String, address: String?) {
		val isRenamed = name != point.name
		if (isRenamed || address.orEmpty() != point.address.orEmpty()) {
			listsOf(point).filter { it.point !== point }.forEach { write(it.point, if (isRenamed) name else it.point.name, it.note, address) }
		}
	}

	private fun write(point: FavouritePoint, name: String, note: String, address: String?) {
		favourites.editFavouriteName(point, freeName(point, name, favourites.getGroup(point)?.points.orEmpty()), point.category, note, address)
	}

	/**
	 * That [name], or if another one of the [points] has it, with a number behind it. OsmAnd counts the place itself too: each note on "Caffè Nero 2" would have made that another
	 * number. And of a place that is known by its name alone "Dropped pin 2" becomes "Dropped pin 3": with two numbers behind it, it would be another place, see [plainName].
	 */
	private fun freeName(point: FavouritePoint, name: String, points: List<FavouritePoint>): String {
		val taken = points.filter { it !== point }.mapTo(HashSet()) { it.name }
		if (name !in taken) {
			return name
		}
		val start = if (point.amenityOriginName.isNullOrEmpty()) name.replace(NUMBER, "") else name
		return generateSequence(2) { it + 1 }.map { "$start $it" }.first { it !in taken }
	}

	/** A new list, or the one that has this name. */
	fun create(name: String, @ColorInt colour: Int): SavedList {
		val id = idFor(name)
		find(id)?.let { return it }
		favourites.addFavoriteGroup(id, colour, OWN_ICON, BackgroundType.CIRCLE)
		favourites.sortAll()
		favourites.saveCurrentPointsIntoFile(true)
		return lists().first { it.id == id }
	}

	/** Another name and colour for a list of the user's own, as it is then. Null if another list has that name. */
	fun change(list: SavedList, name: String, @ColorInt colour: Int): SavedList? {
		val group = favourites.getGroup(list.id) ?: return null
		// One of a folder of OsmAnd's has a slash in its name, and stays there
		val id = if (name.trim() == list.name.trim()) list.id else idFor(name)
		if (id != list.id) {
			val other = find(id)
			if (other != null && other.id != list.id) {
				return null
			}
			favourites.updateGroupName(group, id, false)
		}
		if (colour != list.colour) {
			favourites.updateGroupColor(group, colour, SaveOption.APPLY_TO_ALL, false)
		}
		favourites.sortAll()
		favourites.saveCurrentPointsIntoFile(true)
		return lists().find { it.id == id }
	}

	/** Whether the places of a list show on the map. */
	fun show(list: SavedList, shown: Boolean) {
		favourites.getGroup(list.id)?.let { favourites.updateGroupVisibility(it, shown, true) }
	}

	/** The list and the places in it. */
	fun delete(list: SavedList) {
		favourites.getGroup(list.id)?.let { favourites.delete(setOf(it), null) }
	}

	/** Its group, which OsmAnd may not have yet. */
	private fun group(list: SavedList): FavoriteGroup = favourites.getGroup(list.id)
		?: favourites.addFavoriteGroup(list.id, list.colour, list.icon, BackgroundType.CIRCLE)

	private fun find(id: String): SavedList? =
		lists().find { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }

	/**
	 * The name of the group for a list of this name. With a slash in it OsmAnd would put it into a folder. Its
	 * own word for Favourites means the group without a name, and the one for home, work and the parked car is
	 * taken.
	 */
	private fun idFor(name: String): String {
		val plain = name.trim().replace('/', '-').replace(FavoriteFolderPath.SUBFOLDER_PLACEHOLDER, " ")
		val id = FavoriteGroup.convertDisplayNameToGroupIdName(app, plain)
		return if (id.equals(FavoriteGroup.PERSONAL_CATEGORY, ignoreCase = true)) "$plain places" else id
	}

	/** OsmAnd has 0 for a colour that was never chosen. */
	private fun opaque(@ColorInt colour: Int, other: Int): Int = if (colour == 0) other else colour or (0xFF shl 24)

	companion object {
		private const val OWN_ICON = "special_bookmark"
		private const val SAME_PLACE_METRES = 60.0
		private const val SAME_SPOT_METRES = 10.0
		private const val SAME_PIN_METRES = 1.0
		/** One metre. */
		private const val SPOT_DEGREES = 0.00001
		/** Farther to the north or south it is none of both. */
		private const val NEAR_DEGREES = 0.001
		// OsmAnd's words for stops and stations, for what is of no kind that it knows, and for what has just an article
		private const val TRANSPORT = "transportation"
		private val VAGUE_TYPES = setOf("user_defined_other", MapPoiTypes.OSM_WIKI_CATEGORY)
		private const val CASH_MACHINE = "atm"

		/** The colours a list can have, the first unless another is chosen. */
		val OWN_COLOURS = listOf(0xFF2F6FDE, 0xFF0E8C8C, 0xFF23893F, 0xFFE09B00, 0xFFDE6A1F, 0xFFCF3B30, 0xFFDB3A6B, 0xFF8A4FD3)
			.map { it.toInt() }
	}
}

/** OsmAnd puts a number behind the name of a place where its list has another of that name: "High Street 2". */
private fun plainName(point: FavouritePoint): String = point.name.replace(NUMBER, "")

private val NUMBER = Regex(" \\d+$")

/** The same for all favourites that are one place, which is in several lists: where that is, and what it was saved from, or its name if that was nothing. */
fun savedAs(point: FavouritePoint): Any =
	Triple(point.latitude, point.longitude, point.amenityOriginName.orEmpty().ifEmpty { plainName(point).lowercase() })

/** The saved place that OsmAnd takes a [thing] on the map for. */
fun savedIn(thing: Any?): FavouritePoint? = thing as? FavouritePoint ?: (thing as? PlaceDetailsObject)?.favouritePoint

/** What the sheet of a saved place is of once that is in no list any more: [place], which the maps have there, or else a pin with its name. */
internal fun describeUnsaved(activity: MapActivity, saved: FavouritePoint, place: Amenity?): PointDescription =
	if (place == null) PointDescription(PointDescription.POINT_TYPE_LOCATION, saved.name)
	else activity.mapLayers.poiMapLayer.getObjectName(place) ?: PointDescription(PointDescription.POINT_TYPE_POI, saved.name)

/** Where a saved place is, as that was saved with it. Empty if nobody knew, for which OsmAnd has a sentence, and where the place is called by it. */
internal fun savedAddress(context: Context, point: FavouritePoint): String = point.address.orEmpty().trim().takeUnless {
	it == point.name || it == PointDescription.getAddressNotFoundStr(context) || it == PointDescription.getSearchAddressStr(context)
}.orEmpty()
