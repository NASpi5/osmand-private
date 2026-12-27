package net.osmand.plus.mine.engine

import net.osmand.util.MapUtils
import java.io.IOException

/**
 * Reads the places out of a tile of the map, and nothing else: most of a tile are its houses and streets. It is written
 * in protocol buffers: a number that says which part comes next and how long it is, then that part.
 */
internal class TileReader(private val zoom: Int, private val x: Int, private val y: Int) {

	fun read(tile: ByteArray): List<TilePlace> {
		try {
			val parts = Parts(tile, 0, tile.size)
			while (parts.next()) {
				if (parts.number == LAYER) {
					readLayer(parts)?.let { return it }
				}
			}
			return emptyList()
		} catch (e: IndexOutOfBoundsException) {
			throw IOException("a tile that cannot be read", e)
		}
	}

	/** Null for a layer of other things. */
	private fun readLayer(layer: Parts): List<TilePlace>? {
		val keys = ArrayList<String>()
		val values = ArrayList<String>()
		var extent = EXTENT
		val parts = layer.inside()
		while (parts.next()) {
			when (parts.number) {
				LAYER_NAME -> if (parts.text() != PLACES) return null
				LAYER_KEY -> keys.add(parts.text())
				LAYER_VALUE -> values.add(readValue(parts.inside()))
				LAYER_EXTENT -> extent = parts.value.toDouble()
			}
		}
		val places = ArrayList<TilePlace>()
		val again = layer.inside()
		while (again.next()) {
			if (again.number == LAYER_FEATURE) {
				readPlace(again.inside(), keys, values, extent)?.let(places::add)
			}
		}
		return places
	}

	/** Only words are of use here. */
	private fun readValue(value: Parts): String {
		while (value.next()) {
			if (value.number == VALUE_TEXT) {
				return value.text()
			}
		}
		return ""
	}

	private fun readPlace(place: Parts, keys: List<String>, values: List<String>, extent: Double): TilePlace? {
		var number = 0L
		var word = ""
		var group = ""
		var name = ""
		var latinName = ""
		var englishName = ""
		var right = 0L
		var down = 0L
		while (place.next()) {
			when (place.number) {
				PLACE_NUMBER -> number = place.value
				PLACE_TAGS -> {
					val tags = place.inside()
					while (!tags.isAtEnd) {
						val key = keys[tags.varint().toInt()]
						val value = values[tags.varint().toInt()]
						when (key) {
							"subclass" -> word = value
							"class" -> group = value
							"name" -> name = value
							"name:latin" -> latinName = value
							"name_en" -> englishName = value
						}
					}
				}
				PLACE_GEOMETRY -> {
					// "Go to", and how far that is to the right and down from the corner of the tile
					val geometry = place.inside()
					geometry.varint()
					right = signed(geometry.varint())
					down = signed(geometry.varint())
				}
			}
		}
		if (group in NO_PLACES) {
			return null
		}
		return TilePlace(number, word.ifEmpty { group }, group, name, if (latinName == name) "" else latinName,
			if (englishName == name || englishName == latinName) "" else englishName,
			MapUtils.getLatitudeFromTile(zoom.toFloat(), y + down / extent),
			MapUtils.getLongitudeFromTile(zoom.toDouble(), x + right / extent))
	}

	/** A number that may be below zero is written as 0, -1, 1, -2, 2 and so on. */
	private fun signed(value: Long): Long = (value ushr 1) xor -(value and 1)

	/** Goes through the parts that lie between two spots of the tile. */
	private class Parts(private val bytes: ByteArray, private var at: Int, private val end: Int) {

		/** Which part it is, by the number that the format gives it. */
		var number = 0
			private set

		/** What it says, if that is a number. */
		var value = 0L
			private set
		private var from = 0
		private var to = 0

		val isAtEnd: Boolean get() = at >= end

		fun next(): Boolean {
			if (isAtEnd) {
				return false
			}
			val key = varint().toInt()
			number = key ushr 3
			when (key and 7) {
				0 -> value = varint()
				1 -> at += 8
				2 -> {
					val length = varint().toInt()
					from = at
					to = at + length
					at = to
				}
				5 -> at += 4
				else -> throw IOException("a tile that cannot be read")
			}
			return true
		}

		fun inside() = Parts(bytes, from, to)

		fun text() = String(bytes, from, to - from, Charsets.UTF_8)

		/** Seven bits of the number in each byte, and whether another one follows. */
		fun varint(): Long {
			var result = 0L
			var shift = 0
			while (shift < 64) {
				val next = bytes[at++].toInt()
				result = result or ((next and 127).toLong() shl shift)
				if (next >= 0) {
					return result
				}
				shift += 7
			}
			throw IOException("a tile that cannot be read")
		}
	}

	private companion object {
		const val PLACES = "poi"
		const val EXTENT = 4096.0

		const val LAYER = 3
		const val LAYER_NAME = 1
		const val LAYER_FEATURE = 2
		const val LAYER_KEY = 3
		const val LAYER_VALUE = 4
		const val LAYER_EXTENT = 5
		const val VALUE_TEXT = 1
		const val PLACE_NUMBER = 1
		const val PLACE_TAGS = 2
		const val PLACE_GEOMETRY = 4

		/** What stands in the street and is no place to go to: a quarter of all that a tile of a big city has. */
		val NO_PLACES = setOf("waste_basket", "gate", "bollard", "lift_gate", "cycle_barrier", "sally_port", "stile", "kissing_gate",
			"turnstile", "toll_booth", "border_control", "block", "chain", "swing_gate", "bus_trap", "cattle_grid")
	}
}
