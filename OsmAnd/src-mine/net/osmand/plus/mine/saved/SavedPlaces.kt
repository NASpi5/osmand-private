package net.osmand.plus.mine.saved

import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import net.osmand.NativeLibrary.RenderedObject
import net.osmand.data.Amenity
import net.osmand.data.BackgroundType
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.plus.myplaces.favorites.SaveOption
import net.osmand.shared.favorites.FavoriteFolderPath
import java.text.Collator

/**
 * One of the lists places are saved in. [id]: the name of its group among OsmAnd's favourites. [icon]: the name of
 * the sign that its places get on the map. [isOwn]: it was made on the phone, so it can have another name, or go.
 */
class SavedList(val id: String, val name: String, val icon: String, @ColorInt val colour: Int, val isShown: Boolean,
	val isOwn: Boolean, val points: List<FavouritePoint>)

/**
 * The lists of saved places and what can be done with them. They are OsmAnd's favourites and their groups, so
 * its own screens, its backup and its search have them too. Three lists are always there, as in Google Maps:
 * OsmAnd hears of one with the first place in it. A place is in one list, and has its colour and sign.
 */
class SavedPlaces(private val app: OsmandApplication) {

	/** The lists that are always there. [id]: OsmAnd's group; the one without a name is its own Favourites. */
	private enum class Standing(val id: String, @StringRes val titleId: Int, val icon: String, val colour: Int) {
		FAVOURITES("", R.string.mine_list_favourites, "special_heart", 0xFFDB3A6B.toInt()),
		WANT_TO_GO("Want to go", R.string.mine_list_want_to_go, "special_flag_start", 0xFF23893F.toInt()),
		STARRED("Starred places", R.string.mine_list_starred, "special_star", 0xFFE09B00.toInt())
	}

	private val favourites: FavouritesHelper get() = app.favoritesHelper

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
		point.color = list.colour
		point.setIconIdFromName(list.icon)
		point.backgroundType = group.backgroundType
		val amenity = thing as? Amenity ?: (thing as? BaseDetailsObject)?.syntheticAmenity
		if (amenity != null) {
			point.amenityOriginName = amenity.toStringEn()
			point.amenityExtensions = amenity.getAmenityExtensions(app.poiTypes, true, true, app.language)
		} else if (thing is RenderedObject) {
			point.amenityOriginName = thing.toStringEn()
		}
		return point.takeIf { favourites.addFavourite(it) }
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

	/** Puts a removed place back where it was. */
	fun restore(point: FavouritePoint) {
		favourites.addFavourite(point)
	}

	/** Another name for a place, and a note on it. */
	fun describe(point: FavouritePoint, name: String, note: String) {
		val group = favourites.getGroup(point)
		val isTaken = group != null && group.points.any { it !== point && it.name == name }
		val free = if (group != null && isTaken) group.getUniquePointName(name) else name
		favourites.editFavouriteName(point, free, point.category, note, point.address)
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
		val id = idFor(name)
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

		/** The colours a list can have, the first unless another is chosen. */
		val OWN_COLOURS = listOf(0xFF2F6FDE, 0xFF0E8C8C, 0xFF23893F, 0xFFE09B00, 0xFFDE6A1F, 0xFFCF3B30, 0xFFDB3A6B, 0xFF8A4FD3)
			.map { it.toInt() }
	}
}
