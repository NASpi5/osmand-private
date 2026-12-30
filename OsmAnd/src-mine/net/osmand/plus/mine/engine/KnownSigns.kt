package net.osmand.plus.mine.engine

import net.osmand.PlatformUtil
import net.osmand.binary.ObfConstants
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.osm.PoiType
import net.osmand.osm.edit.Entity.EntityType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.Version
import net.osmand.plus.mine.search.ARTICLE
import net.osmand.plus.mine.search.KNOWN_ON_MAP
import net.osmand.plus.mine.search.KnownPlace
import net.osmand.plus.mine.search.KnownPlaces
import net.osmand.plus.mine.search.isOnRoad
import net.osmand.plus.mine.search.isTownType
import net.osmand.plus.render.RenderingIcons
import net.osmand.util.MapUtils
import java.io.File
import java.io.IOException
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The best-known places of the maps on the phone as signs of the map: the Tower of London shows before the café across the road from it,
 * and from further out. The tiles do not tell how well known a place is, but OsmAnd's maps do, and the search reads that ([KnownPlaces]).
 * What comes of each map is kept in a file, so that the next start has it with its first picture, and a map that is far away has to be
 * read only once.
 */
class KnownSigns(private val app: OsmandApplication) {

	/** The signs of one map. [key]: which map, of what day, in which language, and what app has read it. [leftOut]: see [EngineOverlays.setKnown]. */
	private class Part(val key: String, val count: Int, val leftOut: Set<Long>, val features: String) {

		val map: String get() = key.substringBefore(BETWEEN)

		val line: String get() = listOf(key, count, leftOut.joinToString(","), features).joinToString("\t")

		companion object {
			fun of(line: String): Part {
				val (key, count, leftOut, features) = line.split('\t', limit = 4)
				return Part(key, count.toInt(), leftOut.split(',').filter { it.isNotEmpty() }.mapTo(LinkedHashSet()) { it.toLong() }, features)
			}
		}
	}

	/** [points]: how well known the place is, less where few look for its [kind] on a map. [type]: what it is, and [picture] whose picture it has. */
	private class Sign(val place: KnownPlace, val kind: String, val type: PoiType, val picture: PoiType, val points: Int) {

		/** The zoom from which it shows, see [spread]. */
		var from = LAST_ZOOM + 1

		/** Where it is on the whole map at [zoom], in lengths of [unit] dp from the left and from the top. */
		fun across(zoom: Int, unit: Double) = MapUtils.getTileNumberX(zoom.toFloat(), place.location.longitude) * TILE_DP / unit
		fun down(zoom: Int, unit: Double) = MapUtils.getTileNumberY(zoom.toFloat(), place.location.latitude) * TILE_DP / unit
	}

	/** From [zoom] on those with so many [points] show that are at least so many dp [apart] from all that show already and are better known. */
	private class Step(val zoom: Int, val points: Int, val apart: Double)

	private val file = File(app.cacheDir, FILE)

	/** Those that are known from before, if there are none on the map yet. */
	internal fun restore() {
		if (EngineOverlays.knownCount == 0) {
			put(read())
		}
	}

	/** Which of these [maps] have not been read for their signs yet. */
	internal fun unread(maps: List<File>, language: String): List<File> {
		val known = read().mapTo(HashSet()) { it.key }
		return maps.filter { keyOf(it, language) !in known }
	}

	/** Finds those among the [places], which are all that is known of these [maps], and puts them on the map. On the thread that has read them. */
	@Synchronized
	internal fun show(places: KnownPlaces, maps: List<File>, language: String) {
		val signs = places.all.mapNotNull(::signOf).sortedByDescending { it.points }.groupBy { it.place.file?.file }
		val news = maps.map { partOf(keyOf(it, language), signs[it].orEmpty()) }
		val names = news.mapTo(HashSet()) { it.map }
		val before = read()
		// A map that is no longer on the phone has taken its places along
		val all = news + before.filter { it.map !in names && File(it.map).exists() }
		if (all.map { it.line } != before.map { it.line }) {
			keep(all)
		}
		app.runInUIThread { put(all) }
	}

	/** On the map with them. */
	private fun put(parts: List<Part>) {
		// What is on both sides of a border is on both maps
		EngineOverlays.setKnown(parts.map { it.features }.filter { it.isNotEmpty() }.joinToString(","), parts.sumOf { it.count },
			parts.flatMapTo(HashSet()) { it.leftOut })
	}

	/** [signs]: those of one map, the best known first. */
	private fun partOf(key: String, signs: List<Sign>): Part {
		val leftOut = LinkedHashSet<Long>()
		val named = HashMap<String, ArrayList<LatLon>>()
		val shown = signs.takeWhile { it.points >= KNOWN_ON_MAP }.filter { sign ->
			sign.place.things.mapNotNullTo(leftOut, ::numberOf)
			// Kew Gardens are on the map as a garden and as a protected area
			val same = named.getOrPut(sign.place.localeName) { ArrayList() }
			same.none { MapUtils.getDistance(it, sign.place.location) < SAME_NAME_METRES }.also { same.add(sign.place.location) }
		}
		spread(shown)
		val known = EngineOverlays.Known()
		for (sign in shown) {
			val place = sign.place
			val english = (place.`object` as? Amenity)?.getEnName(false).orEmpty()
			// As the tiles have it: in Latin letters, if there are any for it
			val name = if (english.isEmpty() || isLatin(place.localeName)) place.localeName else english
			known.place(place.things.firstNotNullOfOrNull(::numberOf), place.location.latitude, place.location.longitude, sign.from, sign.kind,
				sign.type.keyName, RenderingIcons.getIconNameForPoiType(sign.picture).orEmpty(), name, place.localeName)
		}
		return Part(key, known.count, leftOut, "$known")
	}

	/**
	 * Finds the zoom from which each of these shows, the best known first: the more room there is around it, the earlier. So the middle of
	 * London has no more signs on the screen than another town, and those that everybody knows; and what is well known in a suburb does
	 * not wait for a zoom at which London would have room for it. Google Maps has some three of them at zoom 11, and six to eleven until
	 * the restaurants come.
	 */
	private fun spread(signs: List<Sign>) {
		for (step in STEPS) {
			// By squares as wide as they are to be apart: what stands too near is in the same one or beside it
			val squares = HashMap<Pair<Int, Int>, ArrayList<Pair<Double, Double>>>()
			val (there, others) = signs.partition { it.from < step.zoom }
			for (sign in there + others.filter { it.points >= step.points }) {
				val x = sign.across(step.zoom, step.apart)
				val y = sign.down(step.zoom, step.apart)
				val column = floor(x).toInt()
				val row = floor(y).toInt()
				val isThere = sign.from < step.zoom
				if (isThere || (column - 1..column + 1).all { i ->
						(row - 1..row + 1).all { j -> squares[Pair(i, j)].orEmpty().none { (a, b) -> hypot(x - a, y - b) < 1.0 } }
					}) {
					squares.getOrPut(Pair(column, row)) { ArrayList() }.add(Pair(x, y))
					sign.from = minOf(sign.from, step.zoom)
				}
			}
		}
	}

	private fun isLatin(name: String): Boolean = name.none { it.isLetter() && it.code > LAST_LATIN && it.code !in MORE_LATIN }

	private fun signOf(place: KnownPlace): Sign? {
		val words = place.things.filterIsInstance<Amenity>().flatMap { it.subType.orEmpty().split(';') }
			.filter { it.isNotEmpty() && it != ARTICLE && it != WIFI && !isOnRoad(it) }.distinct()
		// Towns have their names on the map, and stations and airports signs that go before these
		if (place.`object` !is Amenity || place.localeName.isNullOrEmpty() || words.any(::isTownType)) {
			return null
		}
		val types = words.mapNotNull { app.poiTypes.getPoiTypeByKey(it) }
		if (types.any { it.category?.keyName == TRANSPORT }) {
			return null
		}
		// The map has no word for Trafalgar Square, nor for what is built and has nothing else to it. But a street has its name on the map
		val type = types.firstOrNull { kindOf(it) != null }
			?: (if (words.isEmpty() && (place.isBuilding || place.points >= KNOWN_TO_ALL)) app.poiTypes.getPoiTypeByKey(ATTRACTION) else null)
			?: return null
		val kind = kindOf(type) ?: return null
		// Westminster Abbey is a church, and 10 Downing Street an office
		val isSight = kind == SIGHT || (kind == CIVIC || kind == OTHER) && ATTRACTION in words
		val less = (if (isSight) 0 else LESS[kind] ?: 0) + if (type.keyName in SELDOM) LESS_FOR_SELDOM else 0
		// That it is an attraction says little: Cleopatra's Needle is a memorial as well, and the London Eye a wheel
		val telling = if (type.keyName == ATTRACTION) types.firstOrNull { it != type && kindOf(it) == SIGHT } else null
		return Sign(place, if (isSight) SIGHT else kind, type, telling ?: type, place.points - less)
	}

	/** Null for what has no sign of its own: woods and waters have their names on the map, and few look for a company there. */
	private fun kindOf(type: PoiType): String? {
		val word = type.keyName
		return when {
			word in NO_SIGN -> null
			word in KINDS -> KINDS[word]
			word.endsWith("_church") || word.endsWith("_temple") -> OTHER
			type.filter?.keyName == "accomodation" -> LODGING
			else -> CATEGORIES[type.category?.keyName]
		}
	}

	/** See [TilePlace.number]. */
	private fun numberOf(thing: Any): Long? {
		val place = thing as? MapObject ?: return null
		val number = ObfConstants.getOsmObjectId(place)
		return if (number <= 0) null else when (ObfConstants.getOsmEntityType(place)) {
			EntityType.NODE -> number * 10 + 1
			EntityType.WAY -> number * 10 + 2
			EntityType.RELATION -> number * 10 + 3
			else -> null
		}
	}

	/** What the file has: all of it, or nothing if it is not whole. */
	private fun read(): List<Part> = try {
		val text = if (file.isFile) file.readText() else ""
		val lines = text.substringAfter('\n', "")
		if (text.substringBefore('\n') == headOf(lines)) lines.split('\n').filter { it.isNotEmpty() }.map { Part.of(it) } else emptyList()
	} catch (e: IOException) {
		LOG.warn("Map engine: could not read the best-known places", e)
		emptyList()
	}

	private fun keep(parts: List<Part>) {
		try {
			val lines = parts.joinToString("\n") { it.line }
			// Never half of it, whatever happens meanwhile
			val draft = File(file.path + ".new")
			draft.writeText(headOf(lines) + '\n' + lines)
			if (!draft.renameTo(file)) {
				draft.delete()
			}
		} catch (e: IOException) {
			LOG.warn("Map engine: could not keep the best-known places", e)
		}
	}

	private fun headOf(lines: String) = "$VERSION ${lines.length} ${lines.hashCode()}"

	/** With the version of the app: another one may know of better signs. Until it has read the map it shows those from before. */
	private fun keyOf(map: File, language: String) = listOf(map.path, map.lastModified(), language, Version.getAppVersion(app)).joinToString(BETWEEN)

	private companion object {
		val LOG = PlatformUtil.getLog(KnownSigns::class.java)

		const val FILE = "mapsand-known.txt"
		/** Another number for each change of what the file has, or of who is in it. */
		const val VERSION = 3
		const val BETWEEN = "|"

		/** The kinds of the map's signs, as mine-style/make_style.py has their colours. */
		const val SIGHT = "sight"
		const val OUTDOORS = "outdoors"
		const val FOOD = "food"
		const val SHOP = "shop"
		const val HEALTH = "health"
		const val LODGING = "lodging"
		const val CIVIC = "civic"
		const val OTHER = "other"

		/** At [LAST_ZOOM] and closer all that is known has a sign where there is room for one. London has some seven hundred. */
		const val LAST_ZOOM = 17
		val STEPS = listOf(Step(11, 2800, 130.0), Step(12, 1900, 120.0), Step(13, KNOWN_ON_MAP, 120.0), Step(14, KNOWN_ON_MAP, 120.0),
			Step(15, KNOWN_ON_MAP, 170.0), Step(16, KNOWN_ON_MAP, 110.0), Step(LAST_ZOOM, KNOWN_ON_MAP, 70.0))
		const val KNOWN_TO_ALL = 2800

		/** How wide a tile of the engine's is on the screen. */
		const val TILE_DP = 512

		/** Who looks at a map of a town looks for its sights before all. */
		val LESS = mapOf(LODGING to 400, CIVIC to 400, FOOD to 300, OTHER to 300, HEALTH to 200)
		val SELDOM = setOf("school", "music_school", "prison", "embassy", "artwork")
		const val LESS_FOR_SELDOM = 300

		const val SAME_NAME_METRES = 1000.0

		const val LAST_LATIN = 0x24F
		val MORE_LATIN = 0x1E00..0x1EFF

		const val ATTRACTION = "attraction"
		const val WIFI = "internet_access_yes"
		const val TRANSPORT = "transportation"

		/** By OsmAnd's categories, and by its types where a category has several kinds or few that have a sign. */
		val CATEGORIES = mapOf("tourism" to SIGHT, "sustenance" to FOOD, "shop" to SHOP)
		val KINDS = HashMap<String, String>().apply {
			for ((kind, words) in listOf(
				SIGHT to "theatre cinema gallery arts_centre music_venue events_venue planetarium stadium library bridge tower observatory "
					+ "telescope lighthouse windmill watermill pier lock_gate dam water_park",
				OUTDOORS to "park garden recreation_ground village_green nature_reserve protected_area playground swimming_pool golf_course "
					+ "sports_centre ice_rink equestrian cemetery grave_yard viewpoint beach peak hill volcano waterfall cave_entrance marina "
					+ "square miniature_golf",
				FOOD to "nightclub",
				SHOP to "retail",
				HEALTH to "hospital",
				LODGING to "camp_site caravan_site resort",
				CIVIC to "college university school music_school courthouse townhall embassy office_diplomatic consulate government prison "
					+ "conference_centre community_centre",
				OTHER to "club_social club_freemasonry place_of_worship mosque synagogue shinto_shrine monastery")) {
				words.split(' ').associateWithTo(this) { kind }
			}
		}
		val NO_SIGN = setOf("information", "information_guidepost", "trailhead", "historic_building", "picnic_site", "tomb")
	}
}
