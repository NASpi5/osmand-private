package net.osmand.plus.mine.search

import androidx.annotation.DrawableRes
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.saved.savedAs
import net.osmand.plus.mine.transit.AllLines
import net.osmand.plus.mine.transit.NamedLine
import net.osmand.plus.mine.transit.TflLines
import net.osmand.plus.mine.transit.TransitSources
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/** A row that is there with the key that is pressed. [icon] is 0 for that of what it stands for. [number]: see [Recent.number]. */
class QuickRow(val result: SearchResult, val text: ResultText, @DrawableRes val icon: Int = 0, val shortcut: Shortcut? = null,
	val number: String? = null)

/**
 * The rows that stand above what a search finds, and need none: the line of public transport or the kind of places that is typed, home and
 * work, what was looked for before, the saved places. All of it is in memory, so that the list follows each key at once.
 */
class QuickRows(private val app: OsmandApplication, private val kinds: PlaceKinds, private val questions: Questions,
	private val texts: RowTexts, private val lastFix: LastFix, private val lines: TflLines, private val sources: TransitSources) : SearchWords {

	/** [text]: what the [question] was read from, if it can be a line of public transport. [onlyPlaces]: a place is being chosen, and a kind of places is none. */
	fun read(text: String, question: Question, recents: List<Recent>, shortcuts: List<Shortcut>, onlyPlaces: Boolean): List<QuickRow> {
		val ranking = NameRanking(question.name)
		val named = question.kind.takeIf { question.where.isEmpty() && !onlyPlaces }
		val areLines = !onlyPlaces && !question.isRoute && !question.isNearMe && areLinesHere
		val ofLines = if (areLines) lines.of(text) else emptyList()
		val rows = ArrayList<QuickRow>()
		if (areLines && lines.areAllMeant(text)) {
			rows.add(rowOfAll())
		}
		ofLines.filter { it.isMeant }.mapTo(rows, ::row)
		if (named != null) {
			rows.add(row(search(named, question.isNearMe, question.wishes)))
		}
		if (!onlyPlaces) {
			questions.completions(question).mapTo(rows) { row(search(it.kind!!, it.isNearMe, it.wishes)) }
		}
		if (question.name.length >= LEAST_LETTERS) {
			shortcuts.filter { it.point != null && ranking.fits(it.title) }.mapTo(rows, ::row)
		}
		if (question.name.isNotEmpty()) {
			recents.filter { ranking.fits(it.name) && !(onlyPlaces && it.isWords) && rows.none { row -> row.text.title == it.name } }
				.take(if (named != null) MOST_WITH_KIND else MOST_RECENT)
				.mapTo(rows) {
					QuickRow(it.result, ResultText(it.name, it.detail, texts.distanceTo(it.result)), R.drawable.mine_ic_history, number = it.number)
				}
			saved(ranking).filter { place -> rows.none { isSame(it, place) } }.take(MOST_SAVED).mapTo(rows) { it }
		}
		ofLines.filter { line -> !line.isMeant && rows.none { it.text.title == line.line.title } }.mapTo(rows, ::row)
		if (named == null && !onlyPlaces) {
			kinds.begunBy(question.name).map { row(search(it, question.isNearMe, question.wishes)) }
				.filter { kind -> rows.none { it.text.title == kind.text.title } }.take(MOST_KINDS).mapTo(rows) { it }
		}
		return rows
	}

	/** The lines are those of London, for whoever is there. */
	val areLinesHere: Boolean get() = sources.isOfTfl(lastFix.origin())

	private fun row(line: NamedLine): QuickRow = rowOf(line, line.line.title)

	/** How all of them run. */
	fun rowOfAll(): QuickRow = rowOf(AllLines, app.getString(R.string.mine_lines_state), R.drawable.mine_ic_metro)

	private fun rowOf(thing: Any, title: String, @DrawableRes icon: Int = 0): QuickRow = SearchResult().apply {
		objectType = ObjectType.POI_TYPE
		`object` = thing
		localeName = title
	}.let { QuickRow(it, texts.describe(it), icon) }

	override fun titleOf(result: SearchResult): String = texts.describe(result).title

	override fun savedKeyOf(result: SearchResult): Any? = (result.`object` as? FavouritePoint)?.let { savedAs(it) }

	override fun savedListOf(result: SearchResult): String? = (result.`object` as? FavouritePoint)?.category

	override fun rowOf(kind: PlaceKind, question: Question, near: SearchResult?): SearchResult =
		result(search(kind, question.isNearMe, question.wishes, near, !question.isBeside))

	/** What a row for the kind stands for: those in view, around the phone, or around a [place], or in it if that [isInside]. */
	fun search(kind: PlaceKind, isNearMe: Boolean, wishes: Set<Wish>, place: SearchResult? = null, isInside: Boolean = false): KindSearch {
		val where = when {
			place != null -> titleAt(kind.title, place, isInside)
			isNearMe -> app.getString(R.string.mine_kind_near_me, kind.title)
			else -> kind.title
		}
		val isLarge = when (val town = place?.`object`) {
			is City -> town.type in TOWNS
			is Amenity -> town.subType !in PARTS
			else -> true
		}
		return KindSearch(kind, (listOf(where) + wishes.map { it.words }).joinToString(" "),
			place?.let(texts::describe)?.detail ?: soldAt(kind), place?.location ?: if (isNearMe) lastFix.get() else null,
			if (place != null && isTown(place) && isLarge) TOWN_ZOOM else KindSearch.CLOSE_ZOOM, wishes)
	}

	/** Of what one wants to have, where that is: "Butchers, steakhouses and more". Empty for a kind of places. */
	private fun soldAt(kind: PlaceKind): String {
		val all = kind.soldAt
		return when (all.size) {
			0 -> ""
			1 -> all[0]
			else -> app.getString(if (all.size == 2) R.string.mine_sold_at_two else R.string.mine_sold_at_more, all[0], inText(all[1]))
		}
	}

	/** "Pubs near King's Cross", or, if they are to be inside of a town, "Pubs in Camden". */
	override fun titleAt(title: String, place: SearchResult, isInside: Boolean): String =
		app.getString(if (isInside && isToBeIn(place)) R.string.mine_kind_in else R.string.mine_kind_near, title, texts.describe(place).title)

	/** The same as a result of the search. */
	fun result(search: KindSearch): SearchResult = SearchResult().apply {
		objectType = ObjectType.POI_TYPE
		`object` = search
		localeName = search.title
	}

	private fun row(search: KindSearch): QuickRow = result(search).let { QuickRow(it, texts.describe(it)) }

	/** For those in view. */
	fun rowOf(kind: PlaceKind): QuickRow = row(search(kind, false, emptySet()))

	/** Home or work, by that name. */
	fun placeOf(shortcut: Shortcut): SearchResult = result(shortcut.point!!).apply { localeName = shortcut.title }

	private fun row(shortcut: Shortcut): QuickRow {
		val point = shortcut.point!!
		val result = result(point)
		// The place has the name "Home", and its address
		return QuickRow(result, ResultText(shortcut.title, point.address.orEmpty(), texts.distanceTo(result)), shortcut.iconId, shortcut)
	}

	private fun saved(ranking: NameRanking): List<QuickRow> {
		// One that is in several lists is there from the first of them
		val lists = HashMap<Any, String?>()
		return app.favoritesHelper.favouritePoints.asSequence()
			.filter { it.isVisible && it.specialPointType == null && ranking.fits(it.getDisplayName(app)) }
			.filter { point -> lists.getOrPut(savedAs(point)) { point.category } == point.category }
			.take(MOST_SAVED * 2)
			.map { point ->
				val result = result(point)
				val list = if (point.category.isNullOrEmpty()) app.getString(R.string.shared_string_favorites)
					else point.getCategoryDisplayName(app)
				QuickRow(result, ResultText(point.getDisplayName(app), list, texts.distanceTo(result)), R.drawable.mine_ic_bookmark_full)
			}.toList()
	}

	private fun result(point: FavouritePoint): SearchResult = SearchResult().apply {
		objectType = ObjectType.FAVORITE
		`object` = point
		localeName = point.getDisplayName(app)
		location = LatLon(point.latitude, point.longitude)
		preferredZoom = SAVED_ZOOM
	}

	private fun isSame(row: QuickRow, other: QuickRow): Boolean {
		val here = row.result.location ?: return false
		val there = other.result.location ?: return false
		return MapUtils.getDistance(here, there) <= SAME_METRES && row.text.title.equals(other.text.title, ignoreCase = true)
	}

	private companion object {
		/** "h" is not yet home. */
		const val LEAST_LETTERS = 2
		const val MOST_RECENT = 3
		const val MOST_WITH_KIND = 2
		const val MOST_SAVED = 2
		const val MOST_KINDS = 2
		const val SAME_METRES = 200.0
		/** Of what is no town. */
		const val SAVED_ZOOM = 16
		/** A town, not its streets. */
		const val TOWN_ZOOM = 13
		val TOWNS = setOf(CityType.CITY, CityType.TOWN, CityType.BOROUGH, CityType.DISTRICT, CityType.BOUNDARY)
		val PARTS = setOf("village", "hamlet", "suburb", "neighbourhood", "quarter")
	}
}
