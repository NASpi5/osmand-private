package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.data.Street
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.FileNameTranslationHelper
import net.osmand.plus.mine.place.placeKind
import net.osmand.plus.mine.transit.AllLines
import net.osmand.plus.mine.transit.NamedLine
import net.osmand.plus.mine.transit.aboutLine
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/** One line of results, as text. */
class ResultText(val title: String, val detail: String, val distance: String)

/**
 * What the rows of the search page say of what was found, as Google Maps does: its name, then what it is and where, then
 * how far. OsmAnd puts the number of a house after its street or alone in the title, and names all that a place has.
 */
class RowTexts(private val app: OsmandApplication, private val lastFix: LastFix) {

	fun describe(result: SearchResult): ResultText {
		val found = result.`object`
		val (title, detail) = when {
			found is KindSearch -> found.title to found.detail
			found is PlaceLink -> app.getString(R.string.mine_open_link) to found.site
			found is NamedLine -> found.line.title to aboutLine(app, found.line)
			found is AllLines -> app.getString(R.string.mine_lines_state) to app.getString(R.string.mine_lines_state_about)
			found is OnlinePlace -> found.name to line(found.kind, found.detail)
			found is Amenity -> describe(found, result)
			found is City -> QuickSearchListItem.getName(app, result).orEmpty() to line(
				if (found.type == CityType.POSTCODE) app.getString(R.string.postcode) else QuickSearchListItem.getCityTypeStr(app, found.type),
				region(result))
			result.objectType == ObjectType.HOUSE -> describeHouse(result)
			result.objectType == ObjectType.STREET -> {
				val (street, part) = parts(plain(result.localeName))
				street to listOf(part, result.localeRelatedObjectName.orEmpty()).filter { it.isNotEmpty() }.distinct().joinToString(", ")
			}
			else -> QuickSearchListItem(app, result).let { it.name.orEmpty() to line(it.typeName, it.address) }
		}
		return ResultText(title, detail, distanceTo(result))
	}

	/** How far it is from the phone, or from the middle of the map where the phone does not know. Empty for no place. */
	fun distanceTo(result: SearchResult): String {
		val place = result.location ?: return ""
		if (result.objectType?.hasLocation() != true) {
			return ""
		}
		val from = lastFix.get() ?: app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }
		return OsmAndFormatter.getFormattedDistance(MapUtils.getDistance(from, place).toFloat(), app)
	}

	private fun describe(place: Amenity, result: SearchResult): Pair<String, String> {
		// A route or a piste is told by its length
		if (place.isRouteTrack) {
			return QuickSearchListItem(app, result).let { it.name.orEmpty() to line(it.typeName, it.address) }
		}
		val name = shownName(app, place)
		val kind = placeKind(place)
		// "London, Camden Town"
		val town = result.cityName?.substringBefore(',')?.trim().orEmpty()
		val where = listOf(streetAddress(place), town).filter { it.isNotEmpty() && !it.equals(name, ignoreCase = true) }
		return name.ifEmpty { kind } to line(if (name.isEmpty()) "" else kind, where.joinToString(", "))
	}

	/** The part of the world that the map with the town is of. The map of the whole world tells nothing. */
	private fun region(result: SearchResult): String = result.file?.file?.name?.takeUnless { it.startsWith("World", ignoreCase = true) }
		?.let { FileNameTranslationHelper.getFileName(app, app.regions, it, ", ", false, false) }.orEmpty()

	/** "10" on the "Downing Street (City of Westminster)" is 10 Downing Street, City of Westminster. */
	private fun describeHouse(result: SearchResult): Pair<String, String> {
		val street = result.relatedObject as? Street
		val (name, part) = parts(result.localeRelatedObjectName.orEmpty())
		val town = plain(street?.city?.getName(app.settings.MAP_PREFERRED_LOCALE.get(), true))
		// A house without a street is on one that is called after its village: "<Tetsworth>"
		val road = plain(name).ifEmpty { town }
		return "${result.localeName} $road".trim() to line(if (MissingHouse.isAbout(result)) app.getString(R.string.mine_house_about) else "",
			listOf(part, town).filter { it.isNotEmpty() && it != road }.distinct().joinToString(", "))
	}

	private fun plain(name: String?): String = name.orEmpty().replace("<", "").replace(">", "").trim()

	/** A street has the part of the town in brackets where the town has two of that name. */
	private fun parts(street: String?): Pair<String, String> {
		val text = street.orEmpty().trim()
		val at = text.lastIndexOf('(')
		return if (at > 0 && text.endsWith(')')) text.substring(0, at).trim() to text.substring(at + 1, text.length - 1).trim()
			else text to ""
	}

	private fun line(vararg parts: String?): String = parts.filter { !it.isNullOrBlank() }.distinct().joinToString(" · ")
}
