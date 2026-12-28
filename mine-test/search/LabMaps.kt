package net.osmand.plus.mine.search

import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.BinaryMapIndexReader.SearchPoiTypeFilter
import net.osmand.data.Amenity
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

	/** How many places [KnownPlaces] keeps, and what reading them costs. */
	fun tellKnown(say: (String) -> Unit) {
		val runtime = Runtime.getRuntime()
		fun used(): Long {
			repeat(3) { System.gc() }
			return (runtime.totalMemory() - runtime.freeMemory()) shr 10
		}
		for (reader in open()) {
			val before = used()
			val began = System.nanoTime()
			val known = KnownPlaces().read(reader)
			val millis = (System.nanoTime() - began) / 1_000_000
			val places = known.filterIsInstance<Amenity>()
			say("known places of ${reader.file.name} (${reader.file.length() shr 20} MB): ${known.size} in $millis ms, ${used() - before} kB; " +
				"towns " + known.filterIsInstance<net.osmand.data.City>().groupingBy { it.type }.eachCount() + ", stations ${places.count { isStation(it) }}" +
				", fame " + listOf(901, 1000, 1200, 1500, 2000, 2400).joinToString { least -> "$least+ ${places.count { it.travelEloNumber >= least }}" } +
				", other names ${places.sumOf { it.getNamesMap(true).size }}, facts ${places.sumOf { it.additionalInfoKeys.size }}")
			say("  " + places.sortedByDescending { it.travelEloNumber }.filterIndexed { i, _ -> i % (places.size / 40 + 1) == 0 }
				.joinToString("; ") { "${it.name} ${it.travelEloNumber} ${it.subType}" })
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

	private companion object {
		val WIDTHS = listOf(700, 3000, 12_000, 40_000)
		const val LEAST = 6
	}
}
