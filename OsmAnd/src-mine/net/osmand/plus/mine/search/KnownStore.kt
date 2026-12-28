package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.osm.MapPoiTypes
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchSettings
import net.osmand.util.MapUtils
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * Keeps the [KnownPlaces] in a file. To read them out of the maps takes a phone some seconds, and somebody who opens the app to look for
 * a place types its name before that. The file has them at once, as long as the maps are the same and the phone is still around there.
 */
internal class KnownStore(private val file: File, private val types: MapPoiTypes) {

	/** The [places], and the spot that they were read for. */
	class Kept(val places: KnownPlaces, val around: LatLon)

	/** [source]: what they were read from, and how. The rows of the [places] have one of these [maps] each. */
	@Throws(IOException::class)
	fun write(places: KnownPlaces, around: LatLon, source: String, maps: List<BinaryMapIndexReader>) {
		val draft = File(file.path + ".new")
		DataOutputStream(draft.outputStream().buffered(BUFFER)).use { out ->
			out.writeInt(VERSION)
			out.writeUTF(source)
			out.write(around)
			out.write(places.chains.entries) { (name, count) ->
				writeUTF(name)
				writeInt(count)
			}
			out.write(places.all) { place -> write(place, maps) }
		}
		// Never half of it, whatever happens meanwhile
		if (!draft.renameTo(file)) {
			draft.delete()
		}
	}

	/** Null if the file is of another [source], or for a spot that is more than so many [metres] from the one [around] which they are wanted. */
	fun read(around: LatLon, metres: Double, source: String, maps: List<BinaryMapIndexReader>, settings: SearchSettings): Kept? {
		if (!file.isFile) {
			return null
		}
		return try {
			DataInputStream(file.inputStream().buffered(BUFFER)).use { input ->
				if (input.readInt() != VERSION || input.readUTF() != source) {
					return null
				}
				val spot = input.readSpot()
				if (MapUtils.getDistance(spot, around) >= metres) {
					return null
				}
				val chains = input.readAll { readUTF() to readInt() }.toMap()
				val phrase = SearchPhrase.emptyPhrase(settings)
				Kept(KnownPlaces(input.readAll { readPlace(phrase, maps) }, chains, isEachOnce = true), spot)
			}
		} catch (e: IOException) {
			LOG.warn("Known places: the file cannot be read", e)
			null
		} catch (e: RuntimeException) {
			LOG.warn("Known places: the file is not whole", e)
			null
		}
	}

	private fun DataOutputStream.write(place: KnownPlace, maps: List<BinaryMapIndexReader>) {
		writeInt(place.points)
		writeBoolean(place.isGuess)
		writeBoolean(place.isBuilding)
		writeInt(maps.indexOfFirst { it === place.file })
		writeUTF(place.objectType.name)
		writeInt(place.preferredZoom)
		writeUTF(place.localeName.orEmpty())
		write(place.otherNames.orEmpty()) { writeUTF(it) }
		writeUTF(place.cityName.orEmpty())
		write(place.things) { writeThing(it as MapObject) }
	}

	private fun DataInputStream.readPlace(phrase: SearchPhrase, maps: List<BinaryMapIndexReader>): KnownPlace {
		val points = readInt()
		val isGuess = readBoolean()
		val isBuilt = readBoolean()
		val map = maps.getOrNull(readInt())
		val type = ObjectType.valueOf(readUTF())
		val zoom = readInt()
		val name = readUTF()
		val names = readAll { readUTF() }
		val town = readUTF()
		val things = readAll { readThing() }
		return KnownPlace(phrase, points, isGuess, things.drop(1)).apply {
			isBuilding = isBuilt
			objectType = type
			preferredZoom = zoom
			localeName = name
			otherNames = names
			cityName = town.ifEmpty { null }
			`object` = things[0]
			location = things[0].location
			file = map
			if (things[0] is City) {
				relatedObject = map
				localeRelatedObjectName = map?.regionName
			}
		}
	}

	private fun DataOutputStream.writeThing(thing: MapObject) {
		writeBoolean(thing is City)
		writeLong(thing.id ?: NO_NUMBER)
		write(thing.location)
		writeUTF(thing.name)
		writeUTF(thing.getEnName(false))
		write(thing.getNamesMap(false).entries) { (language, name) ->
			writeUTF(language)
			writeUTF(name)
		}
		if (thing is City) {
			writeUTF(thing.type.name)
			writeLong(thing.fileOffset)
			write(thing.bbox31?.toList().orEmpty()) { writeInt(it) }
		} else if (thing is Amenity) {
			writeUTF(thing.type.keyName)
			writeUTF(thing.subType)
			writeInt(thing.travelEloNumber)
			write(thing.additionalInfoKeys) { key ->
				writeUTF(key)
				writeUTF(thing.getAdditionalInfo(key).orEmpty())
			}
		}
	}

	private fun DataInputStream.readThing(): MapObject {
		val isTown = readBoolean()
		val id = readLong()
		val at = readSpot()
		val name = readUTF()
		val english = readUTF()
		val names = readAll { readUTF() to readUTF() }
		val thing = if (isTown) {
			City(CityType.valueOf(readUTF())).also { town ->
				town.fileOffset = readLong()
				town.bbox31 = readAll { readInt() }.takeIf { it.isNotEmpty() }?.toIntArray()
			}
		} else {
			Amenity().also { place ->
				place.type = types.getPoiCategoryByName(readUTF(), true)
				place.subType = readUTF()
				place.travelEloNumber = readInt()
				readAll { place.setAdditionalInfo(readUTF(), readUTF()) }
			}
		}
		thing.id = id.takeIf { it != NO_NUMBER }
		thing.location = at
		thing.name = name
		if (english.isNotEmpty()) {
			thing.setEnName(english)
		}
		names.forEach { (language, text) -> thing.setName(language, text) }
		return thing
	}

	private fun DataOutputStream.write(spot: LatLon) {
		writeDouble(spot.latitude)
		writeDouble(spot.longitude)
	}

	private fun DataInputStream.readSpot() = LatLon(readDouble(), readDouble())

	private fun <T> DataOutputStream.write(all: Collection<T>, one: DataOutputStream.(T) -> Unit) {
		writeInt(all.size)
		all.forEach { one(it) }
	}

	private fun <T> DataInputStream.readAll(one: DataInputStream.() -> T): List<T> {
		val count = readInt()
		return (0 until count).mapTo(ArrayList()) { one() }
	}

	private companion object {
		val LOG = PlatformUtil.getLog(KnownStore::class.java)
		/** Another number for each change of what the file has. */
		const val VERSION = 1
		const val BUFFER = 1 shl 16
		const val NO_NUMBER = Long.MIN_VALUE
	}
}
