package net.osmand.plus.mine.search

import kotlin.LazyThreadSafetyMode.NONE
import kotlin.math.log2
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/** Two things on the map this near to each other that one article is linked to are one place. */
private const val SAME_NUMBER_METRES = 2000.0

/**
 * One of the [KnownPlaces], as a row of the list. Of its place it has no more than a row tells: once it is tapped, that is looked up
 * on its map. [points]: how well known it is, see [KnownPlaceReader]. That [isGuess] where the map has no more than what kind of place it is.
 * [others]: what the maps have for the same place besides.
 */
internal class KnownPlace(phrase: SearchPhrase, points: Int, isGuess: Boolean, private var others: List<Any> = emptyList()) : SearchResult(phrase) {

	var points = points
		private set

	var isGuess = isGuess
		private set

	/** All that is this place on the maps. */
	val things: List<Any> get() = listOf(`object`) + others

	/** The map does not say what kind of place it is, but that somebody has built it: 30 St Mary Axe, and not the Strand. */
	var isBuilding = false

	/** The words of each name that people have for it here, as the map calls it. */
	val ownNames: List<List<String>> by lazy(NONE) {
		(listOf(localeName) + namesWithoutTown(this)).map(::coreOf).filter { it.isNotEmpty() }.distinct()
	}

	/** The same with its other names, and with "station" behind that of a station. */
	val names: List<List<String>> by lazy(NONE) {
		(ownNames + otherNames.orEmpty().map(::coreOf).filter { it.isNotEmpty() }).distinct()
	}

	/**
	 * How likely somebody [around] there means it: the farther away it is, the fewer think of it. What is [near] metres away has to be that
	 * much better known than what is right here, see [BY_DISTANCE].
	 */
	fun pointsFrom(around: LatLon, near: Double = NEAR_METRES): Double = pointsFrom(around, location, points, near)

	/** Something else on a map is this place too. [more]: what being this kind of place adds to how well that is known. */
	fun unite(other: KnownPlace, more: Int = 0) {
		if (isThis(other.`object`)) {
			return
		}
		points = when {
			isGuess && !other.isGuess -> other.points + more
			!isGuess && other.isGuess -> points
			else -> maxOf(points, other.points + more)
		}
		isGuess = isGuess && other.isGuess
		isBuilding = isBuilding || other.isBuilding
		others = others + other.`object` + other.others
	}

	/**
	 * The search of the maps has found the same place. A street that has an article comes as one with it. And of the square and the road around it
	 * that the article on Trafalgar Square is linked to that search makes one, by the number of the other.
	 */
	fun isAlso(place: SearchResult): Boolean = isThis(place.`object`) || isThis(place.spatialResult?.unitedObject?.syntheticAmenity)
		|| isOfSameArticle(place)

	private fun isOfSameArticle(place: SearchResult): Boolean {
		val number = (`object` as? Amenity)?.wikidata?.ifEmpty { null } ?: return false
		return number == (place.`object` as? Amenity)?.wikidata
			&& place.location?.let { MapUtils.getDistance(it, location) <= SAME_NUMBER_METRES } == true
	}

	private fun isThis(thing: Any?): Boolean = isSame(thing, `object`) || others.any { isSame(thing, it) }

	companion object {
		/** OsmAnd takes two for the same only if they have the same types as well, in the same order. */
		private fun isSame(a: Any?, b: Any?): Boolean =
			a is MapObject && b is MapObject && a.javaClass == b.javaClass && a.id != null && a.id == b.id

		/** Something this far away has to be read about three times as much as what is right here, and so on with each time as far. */
		private const val NEAR_METRES = 10_000.0
		private const val BY_DISTANCE = 330

		/** Sydney is no farther from anybody's mind than Athens. */
		private const val MOST_BY_DISTANCE = 2600.0

		fun pointsFrom(around: LatLon, spot: LatLon, points: Int, near: Double = NEAR_METRES): Double =
			points - minOf(log2(1 + MapUtils.getDistance(spot, around) / near) * BY_DISTANCE, MOST_BY_DISTANCE)
	}
}

/** The [name] that is meant by a misspelt one, and of which [place]. */
internal class Meant(val name: String, val place: KnownPlace)

/**
 * What people look for most by its name, all of it in memory: towns and the parts of them, stations, airports, and what has an
 * article that is read, on the maps around here, and the towns of the world. The list has these with the key that is pressed, where
 * a search of the maps takes some tenths of a second. And a misspelt name is compared with these as a whole, where the maps know
 * single words. [chains]: how many shops there are around here of each of the largest chains. [isEachOnce]: no two of the [places] are the same.
 */
internal class KnownPlaces(places: List<KnownPlace>, val chains: Map<String, Int> = emptyMap(), isEachOnce: Boolean = false) {

	val all = if (isEachOnce) places else eachOnce(places)

	/** By the first letter of each word of their names, and by the first two. */
	private val byStart = HashMap<String, ArrayList<KnownPlace>>()

	/** All words of their names. */
	private val words = HashSet<String>()

	val size: Int get() = all.size

	init {
		for (place in all) {
			val own = place.names.flatten()
			words.addAll(own)
			own.flatMapTo(HashSet()) { listOf(it.take(1), it.take(LETTERS)) }.forEach { start -> byStart.getOrPut(start) { ArrayList() }.add(place) }
		}
	}

	/** The chain with many shops around here that the name is that of, or the beginning: Tesco with "tes", and Tesco Express with "tesco ex". */
	fun chain(name: String): String? {
		val ranking = NameRanking(name)
		val begun = chains.filter { (chain, count) -> count >= LEAST_SHOPS && if (name.length < LEAST_OF_CHAIN) ranking.isNamed(chain) else ranking.begins(chain) }
			.ifEmpty { return null }
		// Of Tesco Express and Tesco Extra each is a Tesco
		val first = begun.maxBy { it.value }.key
		val words = first.split(' ')
		return (1..words.size).map { words.take(it).joinToString(" ") }.firstOrNull { it in begun } ?: first
	}

	/**
	 * Those with that name, or with one that begins with it, and after them what everybody knows with that somewhere in its name:
	 * Buckingham Palace with "palace". What somebody [around] there most likely means comes first.
	 */
	fun named(name: String, around: LatLon): List<KnownPlace> {
		val ranking = NameRanking(name)
		val typed = coreOf(name)
		// "H&M" is no Horniman Museum
		val letters = typed.dropLast(1).filter { it.length == 1 }
		fun isBegun(words: List<String>) = ranking.begins(words) && words.containsAll(letters)
		val begun = ArrayList<Pair<KnownPlace, Double>>()
		val others = ArrayList<Pair<KnownPlace, Double>>()
		// Each station has a "station"
		val word = typed.sortedByDescending { it.length }.let { all -> all.firstOrNull { !STATION.startsWith(it) } ?: all.firstOrNull() }.orEmpty()
		for (place in byStart[word.take(LETTERS)].orEmpty()) {
			val points = place.pointsFrom(around)
			when {
				// "Victoria" is the station before it is the Victoria and Albert Museum, and so is "vict"
				place.ownNames.any(ranking::isNamed) -> begun.add(place to points + BY_WHOLE_NAME)
				// Kew Gardens are the Royal Botanic Gardens
				place.names.any(ranking::isNamed) -> begun.add(place to points + BY_WHOLE_NAME - BY_OTHER_NAME)
				place.ownNames.any { it.size == typed.size && isBegun(it) } && isHere(place, around) -> begun.add(place to points + BY_ALMOST_NAME)
				place.ownNames.any(::isBegun) -> begun.add(place to points)
				place.names.any { it.size == typed.size && isBegun(it) } && isHere(place, around) -> begun.add(place to points + BY_ALMOST_NAME - BY_OTHER_NAME)
				// And with "swiss" few think of the Swiss Re Building, which is 30 St Mary Axe now
				place.names.any(::isBegun) -> begun.add(place to points - BY_OTHER_NAME)
				typed.last().length >= LEAST_INSIDE && place.points >= KNOWN_TO_ALL && ranking.fits(place.localeName.orEmpty()) ->
					others.add(place to points)
			}
		}
		return (begun.sortedByDescending { it.second } + others.sortedByDescending { it.second }).take(MOST).map { it.first }
	}

	/**
	 * The best known of that kind that somebody [around] there would go to, or those of a town, [within] so many metres of its middle: with
	 * "museums" that is the British Museum, and not the one next door. Those that take a journey are only told where there is none close by,
	 * as of the airports.
	 */
	fun ofKind(kind: PlaceKind, around: LatLon, within: Double?): List<KnownPlace> {
		val reach = within ?: if (kind.isCloseBy) CLOSE_BY_METRES else HERE_METRES
		val (close, farther) = all.map { it to MapUtils.getDistance(it.location, around) }
			.filter { (place, metres) -> metres <= reach && place.things.any { it is Amenity && kind.accepts(it) } }
			.map { (place, metres) -> Triple(place, metres, place.pointsFrom(around, WALK_METRES)) }
			.filter { it.third >= LEAST_OF_KIND }.sortedByDescending { it.third }.partition { it.second <= CLOSE_METRES }
		return close.ifEmpty { farther }.take(MOST_OF_KIND).map { it.first }
	}

	/**
	 * What is meant, if that name is misspelt: something that is written or said much like it, with the fewest slips, and of several with as
	 * many what people around there think of first. Null if there is none, or if one of these is called just that.
	 */
	fun nearly(name: String, around: LatLon): Meant? {
		val typed = coreOf(name)
		if (typed.sumOf { it.length } < LEAST_LETTERS) {
			return null
		}
		val ranking = NameRanking(name)
		val misspelling = Misspelling(typed, words)
		var best: Meant? = null
		var fewest = Int.MAX_VALUE
		var most = 0.0
		for (place in all) {
			for (other in place.names) {
				val slips = misspelling.slipsTo(other)?.takeIf { it <= fewest } ?: continue
				if (ranking.isNamed(other)) {
					return null
				}
				val points = place.pointsFrom(around)
				if (slips < fewest || points > most) {
					best = Meant(other.joinToString(" "), place)
					fewest = slips
					most = points
				}
			}
		}
		return best
	}

	/**
	 * Each of them once. A town and the article on it are two on the map, and so may be the two halves of a station, or the spot where its
	 * trains stop, if the article is on that. London is on the map of the world too, and the Shard is there as a house and as a sight.
	 */
	private fun eachOnce(places: List<KnownPlace>): List<KnownPlace> {
		val byName = HashMap<List<String>, ArrayList<KnownPlace>>()
		val byNumber = HashMap<String, KnownPlace>()
		// A town is what the maps have as one, and a station the one that trains stop at
		return places.sortedWith(compareBy({ it.`object` !is City }, { isNamedAfter(it) }, { !isServed(it) }, { -it.points })).filter { place ->
			val number = (place.`object` as? Amenity)?.wikidata?.ifEmpty { null }
			val sameNumber = number?.let(byNumber::get)?.takeIf { distance(it, place) < SAME_NUMBER_METRES }
			val sameName = byName.getOrPut(place.ownNames.firstOrNull().orEmpty()) { ArrayList() }
			val isAfter = isNamedAfter(place)
			val same = sameNumber ?: sameName.firstOrNull { other ->
				distance(other, place) < when {
					isTown(place) && isTown(other) -> SAME_TOWN_METRES
					isStation(other) && (isStation(place) || isAfter) -> SAME_STATION_METRES
					else -> 0.0
				}
			}
			same?.unite(place, if (isAfter && isStation(same)) OF_STATION else 0)
			val isNew = same == null && !isAfter
			if (isNew) {
				sameName.add(place)
				number?.let { byNumber.putIfAbsent(it, place) }
			}
			isNew
		}
	}

	private fun isHere(place: KnownPlace, around: LatLon): Boolean = MapUtils.getDistance(place.location, around) <= HERE_METRES

	private fun isServed(place: KnownPlace): Boolean = SERVED in (place.`object` as? Amenity)?.subType.orEmpty()

	private fun distance(a: KnownPlace, b: KnownPlace): Double = MapUtils.getDistance(a.location, b.location)

	private companion object {
		const val LETTERS = 2
		/** More than anybody looks through before the maps have told the rest. */
		const val MOST = 12
		const val BY_WHOLE_NAME = 1500
		const val BY_ALMOST_NAME = 500
		const val HERE_METRES = 40_000.0
		/** For one of many nobody goes as far as for the one that has the name. And what few know is worth no more than what is next to it. */
		const val WALK_METRES = 2000.0
		const val CLOSE_METRES = 10_000.0
		const val CLOSE_BY_METRES = 5000.0
		const val LEAST_OF_KIND = 1000
		const val MOST_OF_KIND = 5
		const val BY_OTHER_NAME = 500
		/** So well known is what a word somewhere in its name is enough for, and so many letters of that. */
		const val KNOWN_TO_ALL = 2400
		const val LEAST_INSIDE = 4
		/** Fewer are like too many names. */
		const val LEAST_LETTERS = 5
		/** Two letters are the beginning of any chain, if they are not all of its name as with BP, and so few shops are none that everybody knows. */
		const val LEAST_OF_CHAIN = 3
		const val LEAST_SHOPS = 10
		const val STATION = "station"
		const val SERVED = "public_transport_station"
		const val SAME_TOWN_METRES = 8000.0
		const val SAME_STATION_METRES = 500.0
	}
}
