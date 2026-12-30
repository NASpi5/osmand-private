package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.BinaryMapIndexReader.SearchPoiTypeFilter
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.map.OsmandRegions
import net.osmand.osm.AbstractPoiType
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.search.SearchUICore
import net.osmand.util.Algorithms
import net.osmand.util.MapUtils
import java.io.File
import java.io.RandomAccessFile

/** The maps in a folder, with the engine that searches them, set up as the app does. */
internal class LabMaps(folder: File, phrases: List<File>) {

	private val files = folder.listFiles { file -> file.name.endsWith(".obf") }.orEmpty().sorted()
	private val regions = OsmandRegions(null as String?)
	val types = MapPoiTypes(null).also {
		MapPoiTypes.setDefault(it)
		it.setPoiTranslator(Words(phrases.map(Algorithms::parseStringsXml).reduce { all, more -> all + more }))
		it.init()
	}
	val core: SearchUICore = SearchUICore(types, "", false).apply {
		searchSettings.setOfflineIndexes(open())
		searchSettings.setRegions(regions)
		init(true)
	}

	/** The engine reads the others on a thread of its own. */
	private val readers = open()

	private val knownOf = LinkedHashMap<BinaryMapIndexReader, List<KnownPlace>>()
	private val told = ArrayList<String>()

	/** What the app reads once its search page is there: see [KnownPlaces]. */
	val known: KnownPlaces = open().let { maps ->
		val reader = KnownPlaceReader(types, core.searchSettings.setLangs("en", "", false), HERE)
		val before = used()
		val chains = HashMap<String, Int>()
		for (map in maps) {
			val began = System.nanoTime()
			knownOf[map] = reader.read(map)
			chains.putAll(reader.chainsOf(map))
			told.add("known places of ${map.file.name} (${map.file.length() shr 20} MB): ${knownOf[map]?.size} in ${millisSince(began)} ms")
		}
		told.add("known chains: " + chains.entries.sortedByDescending { it.value }.joinToString("; ") { "${it.key} ${it.value}" })
		val began = System.nanoTime()
		val all = KnownPlaces(knownOf.values.flatten(), chains).also { told.add("known places: ${it.size} put in order in ${millisSince(began)} ms, ${used() - before} kB in all") }
		keep(all, maps)
	}

	/** The app has them from a file at all starts but the first, and so has all that is tried here. */
	private fun keep(places: KnownPlaces, maps: List<BinaryMapIndexReader>): KnownPlaces {
		val file = File.createTempFile("known", ".bin").apply { deleteOnExit() }
		val store = KnownStore(file, types)
		var began = System.nanoTime()
		store.write(places, HERE, "lab", maps)
		told.add("known places: a file of ${file.length() shr 10} kB, written in ${millisSince(began)} ms")
		check(store.read(HERE, 1000.0, "another", maps, core.searchSettings) == null) { "The file is taken for that of other maps" }
		began = System.nanoTime()
		val kept = store.read(HERE, 1000.0, "lab", maps, core.searchSettings.setLangs("en", "", false))!!.places
		told.add("known places: ${kept.size} read from it in ${millisSince(began)} ms")
		return kept
	}

	private fun open(): List<BinaryMapIndexReader> = files.map { BinaryMapIndexReader(RandomAccessFile(it, "r"), it) }

	/** The nearest first. */
	fun nearest(kind: PlaceKind, at: LatLon): List<Amenity> {
		val accepted = kind.accepted(types)
		val filter = object : SearchPoiTypeFilter {
			override fun accept(type: PoiCategory, subcategory: String): Boolean = accepted[type]?.contains(subcategory) == true

			override fun isEmpty(): Boolean = false
		}
		for (metres in WIDTHS) {
			val places = readers.flatMap { reader ->
				if (reader.containsPoiData()) reader.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(at, metres, -1, filter, null)) else emptyList()
			}.filter { it.location != null && MapUtils.getDistance(it.location, at) <= metres && kind.accepts(it) }.distinctBy { it.id ?: it.location }
			if (places.size >= LEAST || metres == WIDTHS.last()) {
				return places.sortedBy { MapUtils.getDistance(it.location, at) }
			}
		}
		return emptyList()
	}

	/** What goes by that name around there. */
	fun named(name: String, at: LatLon): List<Amenity> {
		val area = MapUtils.calculate31Bbox(at.latitude, at.longitude, WIDTHS.last())
		val x = MapUtils.get31TileNumberX(at.longitude)
		val y = MapUtils.get31TileNumberY(at.latitude)
		return readers.flatMap { reader ->
			if (reader.containsPoiData()) reader.searchPoiByName(BinaryMapIndexReader.buildSearchPoiRequest(x, y, name,
				area.left.toInt(), area.right.toInt(), area.top.toInt(), area.bottom.toInt(), null)) else emptyList()
		}.filter { it.location != null && it.name.orEmpty().contains(name, ignoreCase = true) }.sortedBy { MapUtils.getDistance(it.location, at) }
	}

	/** What the maps say in words of the places where one eats, buys or has something done, all over the town, and which of them have one of the [words]. */
	fun survey(words: List<String>, say: (String) -> Unit) {
		val began = System.nanoTime()
		val filter = object : SearchPoiTypeFilter {
			override fun accept(type: PoiCategory, subcategory: String): Boolean = type.keyName in TRADE

			override fun isEmpty(): Boolean = false
		}
		val places = readers.flatMap { reader ->
			if (reader.containsPoiData()) reader.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(HERE, 20_000, -1, filter, null)) else emptyList()
		}.distinctBy { it.id to it.subType }
		say("\nsurvey: ${places.size} places in ${millisSince(began)} ms: " + places.groupingBy { "${it.type.keyName}/${it.subType}" }.eachCount().entries
			.sortedByDescending { it.value }.joinToString("; ") { "${it.key} ${it.value}" })
		val keys = HashMap<String, Int>()
		places.forEach { place -> place.additionalInfoKeys.forEach { keys[it] = (keys[it] ?: 0) + 1 } }
		say("survey keys: " + keys.entries.sortedByDescending { it.value }.filter { it.value > 2 }.joinToString("; ") { "${it.key} ${it.value}" })
		for (key in listOf("description", "cuisine", "brewery", "note", "product", "short_description", "inscription")) {
			val told = places.mapNotNull { it.getAdditionalInfo(key)?.ifBlank { null } }
			say("survey $key: ${told.size}, " + told.take(40).joinToString(" || ") { it.take(160).replace('\n', ' ') })
		}
		for (word in words) {
			val wanted = Regex("\\b" + Regex.escape(word), RegexOption.IGNORE_CASE)
			val from = System.nanoTime()
			val found = places.mapNotNull { place ->
				val name = if (wanted.containsMatchIn(place.name.orEmpty())) "name" else null
				(name ?: place.additionalInfoKeys.firstOrNull { !it.startsWith("name") && wanted.containsMatchIn(it.replace('_', ' ') + " " + place.getAdditionalInfo(it).orEmpty()) })
					?.let { place to it }
			}
			say("survey \"$word\": ${found.size} in ${millisSince(from)} ms, by " + found.groupingBy { it.second }.eachCount().entries.sortedByDescending { it.value }.take(12)
				.joinToString("; ") { "${it.key} ${it.value}" } + " | of " + found.groupingBy { it.first.subType }.eachCount().entries.sortedByDescending { it.value }.take(12)
				.joinToString("; ") { "${it.key} ${it.value}" } + " | " + found.sortedBy { it.second != "description" }.take(12).joinToString("; ") { (place, key) ->
					"${place.name} (${place.subType}, $key=${place.getAdditionalInfo(key).orEmpty().take(120).replace('\n', ' ')})" })
		}
	}

	private fun used(): Long {
		repeat(3) { System.gc() }
		return Runtime.getRuntime().run { totalMemory() - freeMemory() } shr 10
	}

	private fun millisSince(began: Long): Long = (System.nanoTime() - began) / 1_000_000

	/** What reading the known places costs, and whether what their facts make of them is what the search of the maps says that they are. */
	fun tellKnown(say: (String) -> Unit) {
		told.forEach(say)
		for ((map, all) in knownOf) {
			val places = all.filter { it.`object` is Amenity }
			if (places.isEmpty()) {
				continue
			}
			val sample = places.sortedByDescending { it.points }.filterIndexed { i, _ -> i % (places.size / SAMPLE + 1) == 0 }
			say("  " + sample.filterIndexed { i, _ -> i % 10 == 0 }.joinToString("; ") { "${it.localeName} ${it.points} ${(it.`object` as Amenity).subType}" })
			var same = 0
			var sameFirst = 0
			val others = ArrayList<String>()
			for (place in sample) {
				val light = place.`object` as Amenity
				val records = map.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(place.location, NEAR, -1, ALL, null)).filter { it.id == light.id }
				val full = BaseDetailsObject(records, "en").syntheticAmenity
				val (mine, its) = listOf(light, full).map { it.subType.orEmpty().split(';').filter { type -> type != "wiki_place" } }
				if (mine.toSet() == its.toSet()) same++
				if (mine.firstOrNull() == its.firstOrNull()) sameFirst++ else others.add("${place.localeName}: $mine, not $its")
			}
			say("  of ${sample.size} of them $same have the same kinds as in the search, $sameFirst the same one first. Others: " + others.take(40).joinToString("; "))
		}
		for (letter in 'a'..'z') {
			say("  with \"$letter\": " + known.named("$letter", HERE).joinToString("; ") { "${it.localeName} ${it.points}" })
		}
	}

	/** A table of what the maps know on how well known each place with an article is, each town of the world and each station, to see what to make of that. */
	fun writeFame(file: File) = file.bufferedWriter().use { table ->
		table.append("map\tid\tname\ttypes\telo\tqrank\tpeople\tlat\tlon\tnames\tkeys\n")
		for (map in knownOf.keys) {
			val wanted = if (map.file.name.startsWith("World", ignoreCase = true)) setOf("city", "town")
				else setOf("wiki_place", "railway_station", "public_transport_station", "aerodrome")
			val filter = object : SearchPoiTypeFilter {
				override fun accept(type: PoiCategory, subcategory: String): Boolean = subcategory in wanted

				override fun isEmpty(): Boolean = false
			}
			map.searchPoi(BinaryMapIndexReader.buildSearchPoiRequest(0, Int.MAX_VALUE, 0, Int.MAX_VALUE, -1, filter, object : ResultMatcher<Amenity> {
				override fun publish(place: Amenity): Boolean {
					val facts = listOf(Amenity.TRAVEL_ELO, "qrank", Amenity.POPULATION).map { place.getAdditionalInfo(it).orEmpty() }
					val types = listOf(place.subType, place.getAdditionalInfo(Amenity.OSMAND_POI_KEY).orEmpty()) +
						place.additionalInfoKeys.filter { types.getPoiTypeByKey(it) != null }
					val names = NAME_KEYS.mapNotNull(place::getAdditionalInfo)
					// What else is told of it, by the name of each fact alone: how a street differs from a house
					val keys = place.additionalInfoKeys.filter { this@LabMaps.types.getPoiTypeByKey(it) == null && !it.startsWith("name") && ':' !in it }
					table.append((listOf(map.file.name.take(12), place.id, place.getName("en", false), types.distinct().joinToString(";")) + facts +
						listOf(place.location.latitude, place.location.longitude, names.joinToString("|"), keys.joinToString(","))).joinToString("\t") {
							"$it".replace(Regex("[\t\n]"), " ") } + "\n")
					return false
				}

				override fun isCancelled(): Boolean = false
			}))
		}
	}

	fun covers(at: LatLon): Boolean = regions.getRegionsToDownload(at.latitude, at.longitude, ArrayList()).any { name ->
		files.any { it.name.startsWith(name, ignoreCase = true) }
	}

	/** OsmAnd's names of its types, from the app's strings: "Pharmacy;Chemist;Drugstore". */
	private class Words(private val phrases: Map<String, String>) : MapPoiTypes.PoiTranslator {

		override fun getTranslation(type: AbstractPoiType): String? = type.baseLangType?.let { "${getTranslation(it)} (${type.lang.lowercase()})" }
			?: getTranslation(type.formattedKeyName)

		override fun getTranslation(keyName: String): String? = phrases["poi_$keyName"]?.substringBefore(';')

		override fun getEnTranslation(type: AbstractPoiType): String? = getTranslation(type)

		override fun getEnTranslation(keyName: String): String? = getTranslation(keyName)

		override fun getSynonyms(type: AbstractPoiType): String? = getSynonyms((type.baseLangType ?: type).formattedKeyName)

		override fun getSynonyms(keyName: String): String? = phrases["poi_$keyName"]?.substringAfter(';', "")

		override fun getAllLanguagesTranslationSuffix(): String = "all languages"
	}

	companion object {
		/** Trafalgar Square. */
		val HERE = LatLon(51.5080, -0.1281)

		private const val SAMPLE = 400
		private const val NEAR = 60
		private val ALL = object : SearchPoiTypeFilter {
			override fun accept(type: PoiCategory, subcategory: String): Boolean = true

			override fun isEmpty(): Boolean = false
		}
		private val TRADE = setOf("shop", "sustenance", "craft", "service", "healthcare", "finance", "personal_transport", "tourism", "entertainment", "sport", "office")
		private val WIDTHS = listOf(700, 3000, 12_000, 40_000)
		private const val LEAST = 6
	}
}
