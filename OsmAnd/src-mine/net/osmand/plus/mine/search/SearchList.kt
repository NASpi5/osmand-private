package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.data.Street
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.mine.transit.AllLines
import net.osmand.plus.mine.transit.NamedLine
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import kotlin.math.min

/**
 * All that a search has found so far, by where that was. [known]: what many people look for by a name, or by one that it is the beginning
 * of, what is most likely meant around there first. [chain]: the chain with many shops there that such a name is that of. Both are in memory:
 * see [KnownPlaces].
 */
internal class Finds(val known: (String) -> List<KnownPlace>, val chain: (String) -> String?) {

	/** What has the name on the phone, and what the places of a kind are to be near to. */
	var found: Found? = null
	var spots: Found? = null

	/** What has the name around there, where no map on the phone knows it: the name as it was typed, or corrected. */
	var tiled = emptyList<SearchResult>()
	var tiledName = ""

	/** What goes by the words before a kind of places: each Greggs of "greggs bakery", and Soho of "soho restaurants". */
	var called: Found? = null

	/** Of the kind that was typed, those nearest to the phone, or to the first of the places that they are to be near to. */
	var nearest = emptyList<SearchResult>()

	/** The place that a name was typed with, and what has the name around it: Camden, and each Tesco there. */
	var spot: SearchResult? = null
	var atSpot = emptyList<SearchResult>()

	/** Postcodes, and what a service online has by the name. */
	var online = emptyList<SearchResult>()

	/** The well-known places of the world that the name may be the beginning of, and the same for the place after it. */
	var world = emptyList<SearchResult>()
	var worldSpots = emptyList<SearchResult>()

	/** What goes by all of the text, and by the place after it, anywhere in the world, the best first: see [Photon]. It is asked where nobody else knows. */
	var far = emptyList<FarResult>()
	var farSpots = emptyList<FarResult>()

	/** The same, if these are what a kind of places is to be near to. */
	fun at(places: Found): Finds {
		val all = this
		return Finds(known, chain).apply {
			found = all.found
			spots = places
			tiled = all.tiled
			tiledName = all.tiledName
			called = all.called ?: places
			nearest = all.nearest
			spot = all.spot
			atSpot = all.atSpot
			online = all.online
			world = all.world
			worldSpots = all.worldSpots
			far = all.far
			farSpots = all.farSpots
		}
	}
}

/** A place far away, and how well it goes by what was typed. */
internal class FarResult(val result: SearchResult, val match: Match)

/** A town, a part of one, or a country: something to be in, and not near to. */
internal fun isTown(result: SearchResult): Boolean = when (val place = result.`object`) {
	is OnlinePlace -> place.isTown
	is MapObject -> isTown(place)
	else -> false
}

internal fun isTown(place: MapObject): Boolean = place is City || place is Amenity && place.subType.orEmpty().split(';').any(::isTownType)

internal fun isTownType(type: String): Boolean = type in TOWNS

/** How far it is from the middle of a whole town to what is in it. Null for a part of one, and for all else. */
internal fun reachOf(place: SearchResult): Double? {
	val town = place.`object`
	val types = (town as? Amenity)?.subType.orEmpty().split(';')
	return when {
		// Wikipedia tells how large it is
		town is OnlinePlace -> if (!town.isArea || town.zoom > TOWN_ZOOM) null else if (town.zoom > CITY_ZOOM) TOWN_REACH else CITY_REACH
		(town as? City)?.type == CityType.CITY || "city" in types -> CITY_REACH
		(town as? City)?.type == CityType.TOWN || "town" in types -> TOWN_REACH
		else -> null
	}
}

/** Hotels are in a town, and not in an airport or a lake, however large it is: those are near to that. */
internal fun isToBeIn(result: SearchResult): Boolean = isTown(result) && (result.`object` as? OnlinePlace)?.isSpot != true

/** A railway or bus station. */
internal fun isStation(result: SearchResult): Boolean = (result.`object` as? MapObject)?.let { isStation(it) } == true

internal fun isStation(place: MapObject): Boolean = place is Amenity && place.subType.orEmpty().split(';').any(::isStationType)

internal fun isStationType(type: String): Boolean = type in STATIONS

/** A hospital that people know: it has an article. */
private fun isHospital(result: SearchResult): Boolean =
	fameOf(result) >= LEAST_FAME && "hospital" in (result.`object` as? Amenity)?.subType.orEmpty().split(';')

/** An airport that has an article, and not a field to fly from. */
internal fun isAirport(result: SearchResult): Boolean =
	(result.`object` as? Amenity)?.let { !it.wikidata.isNullOrEmpty() && AIRPORT in it.subType.orEmpty().split(';') } == true

/** Where a bus or a train stops: it has its name from what it stops at. But Westminster Pier is a pier as well. */
private fun isStop(result: SearchResult): Boolean =
	typesOf(result).filter { it != "tunnel" && it != "bridge" }.let { all -> all.isNotEmpty() && all.all { "stop" in it || "platform" in it } }

/** All the shops of a brand, as OsmAnd has a row for them. */
internal fun isBrandRow(row: SearchResult): Boolean = row.objectType == ObjectType.POI_TYPE && row.`object` !is AbstractPoiType && row.`object` !is KindSearch

/** A line of public transport is what the text says, and there is a row for that above the list. */
internal fun isLineMeant(result: SearchResult): Boolean = result.`object` is AllLines || (result.`object` as? NamedLine)?.isMeant == true

/** A tunnel, a bridge or a platform of a line has the name of that. */
private fun isPartOfLine(result: SearchResult): Boolean = isStop(result) || typesOf(result).let { all -> all.isNotEmpty() && all.all { it == "tunnel" || it == "bridge" } }

/** What a place is by the map: not that it has an article, or wifi. */
private fun typesOf(result: SearchResult): List<String> = withoutFacts((result.`object` as? Amenity)?.subType.orEmpty().split(';'))

private fun withoutFacts(types: List<String>): List<String> = types.filter { it.isNotEmpty() && it != ARTICLE && it != "internet_access_yes"
	&& !(isOnRoad(it) && ARTICLE in types) }

/** The hump or the table that makes cars go slowly: the road that has one there has the article. */
internal fun isOnRoad(type: String): Boolean = type.startsWith("traffic_calming")

/**
 * It has its name from something else, which who types that name means: the stop of a bus, the docking station "Imperial College", the
 * board at Marylebone station that tells of Bicester Village, a car park, and a plaque or a tunnel that nobody has written about. Or it
 * is no longer there, as the hamlet of Heathrow.
 */
internal fun isNamedAfter(result: SearchResult): Boolean {
	val isUnknown = (result.`object` as? Amenity)?.wikidata.isNullOrEmpty()
	return isStop(result) || typesOf(result).let { all -> all.isNotEmpty() && all.all {
		it in NAMED_AFTER || it.startsWith("seamark") || isOnRoad(it) || isUnknown && (it in NAMED_AFTER_IF_UNKNOWN || it.startsWith("artwork")) } }
}

/** A lift, or a way into a station: no place of its own. */
private fun isDoor(result: SearchResult): Boolean = typesOf(result).let { all -> all.isNotEmpty() && all.all { it in DOORS } }

/** What is left of something, or what was: people go to see that, but Crystal Palace is a part of London now, and Heathrow an airport. */
private fun isPast(result: SearchResult): Boolean = (result.`object` as? OnlinePlace)?.isPast
	?: isPast(result.localeName.orEmpty(), (result.`object` as? Amenity)?.subType.orEmpty().split(';'))

/** The same for a place of that [name], by all that it is on the map. */
internal fun isPast(name: String, types: List<String>): Boolean = name.startsWith("Site of ", ignoreCase = true)
	|| withoutFacts(types).let { all -> all.isNotEmpty() && all.all { it in RUINS } }

/** The map has it for no more than its article: the old City Hall is a building with another name now. */
private fun isOnlyArticle(result: SearchResult): Boolean = result.`object` is Amenity && typesOf(result).isEmpty()

/** Who types its name means this, and not what has that name next door: Soho is a part of London before it is a café. */
internal fun isNotable(place: SearchResult): Boolean = isTown(place) && !isBoundary(place) || isStation(place) || isAirport(place)
	|| fameOf(place) >= KNOWN_FAME

/** The area of a borough, a ward or an estate: nobody goes there by that. */
private fun isBoundary(place: SearchResult): Boolean = (place.`object` as? City)?.type == CityType.BOUNDARY

/** How well known a place of the phone is: at all, and so well that people know it by its name. */
private const val LEAST_FAME = 1000
private const val KNOWN_FAME = 1500

/** From the middle to the edge, in metres. */
private const val CITY_REACH = 12_000.0
private const val TOWN_REACH = 4_000.0

/** The zoom that shows all of it. */
private const val CITY_ZOOM = 11
private const val TOWN_ZOOM = 13

private const val AIRPORT = "aerodrome"

private val STATIONS = setOf("railway_station", "public_transport_station", "subway_station", "historic_railway_station", "bus_station",
	"aerialway_station")

private val NAMED_AFTER = setOf("information", "information_guidepost", "bicycle_rental", "car_sharing", "motorway_junction", "junction",
	"monitoring_station", "abandoned_poi", "subway_entrance", "parking", "parking_entrance", "parking_space", "motorcycle_parking",
	"bicycle_parking", "taxi", "charging_station", "power_substation", "power_transformer", "pumping_station", "telephone_exchange",
	"telecom_exchange", "surveillance", "street_cabinet", "boundary_stone", "historic_milestone", "survey_point", "clock", "post_box",
	"telephone", "bench", "drinking_water", "water_point", "water_tap", "vending_machine", "defibrillator", "recycling", "parcel_locker",
	"emergency_access_point", "ticket", "ticket_validator", "elevator", "toilets", "atm", "entrance", "entrance_main")

private val NAMED_AFTER_IF_UNKNOWN = setOf("tunnel", "bridge", "memorial")

private val DOORS = setOf("elevator", "subway_entrance", "entrance", "entrance_main")
private val DOOR_WORDS = setOf("exit", "exits", "entrance", "entrances", "entry", "lift", "lifts", "elevator", "elevators", "gate", "door")

private val RUINS = setOf("historic_ruins", "archaeological_site", "abandoned_poi")

private val TOWNS = setOf("city", "town", "village", "hamlet", "suburb", "borough", "district", "neighbourhood", "quarter", "county", "state",
	"region", "province", "country")

/** What only the app can say: the words of its rows. */
interface SearchWords {

	fun titleOf(result: SearchResult): String

	/** The same for each list that a saved place is in: OsmAnd has it once for every one. Null for what is not saved. */
	fun savedKeyOf(result: SearchResult): Any? = null

	/** That list. Two of the same are two places: "Night 1" and "Night 2" of a camp. */
	fun savedListOf(result: SearchResult): String? = null

	/** The row for the kind of places that is asked for, or for those near to a place. */
	fun rowOf(kind: PlaceKind, question: Question, near: SearchResult? = null): SearchResult

	/** "Tesco in Camden". */
	fun titleAt(title: String, place: SearchResult, isInside: Boolean): String
}

/** Places of one name, as one row. [name]: what to look for in another part of the map. No [places] while the maps are still at work. */
class Chain(val name: String, val title: String, val places: List<SearchResult>)

/** A row above the list, with the title that it has there. [number]: that of the place at Wikidata, if that is known. */
internal class RowAbove(val title: String, val result: SearchResult, val number: String? = null)

/** What the search key does with what was found. */
internal sealed interface Choice {

	class Open(val result: SearchResult) : Choice

	/**
	 * They go on the map, and into the list over it. [name]: what to look for in another part of the map. [isToTell]: they are streets of
	 * one name, and only the list on the page tells which is where.
	 */
	class ShowAll(val title: String, val results: List<SearchResult>, val name: String = title, val isToTell: Boolean = false) : Choice

	/** Nothing here goes by that name: a service online may know it. */
	data object AskOnline : Choice

	data object None : Choice
}

/**
 * Makes one list of all that was found for a text, the best first and each place once, and tells which of it the search key
 * takes. A new one is made whenever there is more. Nothing of Android in here: what is meant by a text can be tried out on
 * any computer.
 */
internal class SearchList(private val question: Question, private val around: LatLon, private val finds: Finds,
	private val kinds: PlaceKinds, private val words: SearchWords, private val above: List<RowAbove>, private val isChoosing: Boolean) {

	/**
	 * A place that everybody knows. [isNamed]: by just the name that was typed. [length]: of what Wikipedia has to say on it, 0 if it was not
	 * asked. [fame]: as the phone has it, 0 if that does not know.
	 */
	private class Sight(val result: SearchResult, val isNamed: Boolean, val length: Int = 0, val fame: Int = fameOf(result)) {
		val isTold: Boolean get() = length > 0
	}

	private val isLine = above.any { isLineMeant(it.result) }

	/** "Pub the eagle cambridge": where the pubs were to be near to is one itself, and so what all of the text is for. */
	private val meantSpots: List<FarResult> = question.kind?.takeIf { question.isMaybeName && !question.isBeside && !question.isInside }?.let { kind ->
		finds.farSpots.filter { it.match.fit.isSure && (it.result.`object` as OnlinePlace).isOf(kind) } }.orEmpty()

	val isSpotMeant: Boolean get() = meantSpots.isNotEmpty()

	/** A word for a kind of places, only misspelt: "choclate", "resturants". Somewhere in the world a shop has just that on its sign, and nobody means it. */
	private val isKindMisspelt: Boolean by lazy { question.kind == null && question.where.isEmpty()
		&& (finds.found?.takeIf { it.corrected }?.let { kinds.wanted(it.searched.trim()) } ?: kinds.misspelt(question.name)) != null }

	/** What goes by all of the text far away, as far as that is known. */
	private val farOnes: List<FarResult> = meantSpots.ifEmpty { finds.far.takeUnless { it.isEmpty() || isKindMisspelt }.orEmpty() }

	/** There is a place far away that all of the text is for, and nobody has to guess that. */
	val isFarSure: Boolean = farOnes.any { it.match.fit.isSure }

	/** And that is what is meant. */
	private val isFarMeant: Boolean by lazy { isFarSure && !isNearlyCalledHere() }

	/**
	 * A street here that is written nearly so is meant before one of just that name in another part of the world, unless the text says that it is there: "delancy street" is
	 * no street of the Bahamas to somebody in London.
	 */
	private fun isNearlyCalledHere(): Boolean {
		val news = finds.found?.takeIf { it.corrected } ?: return false
		val slips = Misspelling(wordsOf(question.name), emptySet()).slipsTo(wordsOf(news.searched)) ?: return false
		val here = news.results.take(news.fitting).filter { it.objectType != ObjectType.SUGGESTION && it.location != null }.minOfOrNull(::distanceTo) ?: return false
		return slips < MOST_SLIPS && here <= AROUND_METRES && farOnes.none { it.match.fit.isSure && (it.match.isPlaced || distanceTo(it.result) <= here * BEYOND_TIMES) }
	}

	/** A word for a kind of places is nearly what was typed. But a few places have just that for a name: "alchemist". They stand below all of that kind. */
	val isMaybeCalled: Boolean get() = isKindMisspelt && !isLine && !question.isNearMe && points.isEmpty() && named.isEmpty()
	private val farCalled: List<FarResult> = if (isKindMisspelt) finds.far.filter { it.match.fit == Fit.NAMED }.take(MOST_CALLED) else emptyList()

	/** The places of the world are asked for as it was typed. */
	private val asTyped = NameRanking(question.name)

	/**
	 * What the phone has found by the name. Not what it found for another spelling, if the one that was typed has places:
	 * around there, in the tiles of the map, or in the world, as the Eiffel Tower has. London's maps have a Riffel Road.
	 */
	private val own: Found? = finds.found?.takeUnless { news ->
		news.corrected && (isFarMeant || finds.tiled.isNotEmpty() && news.searched.trim() != finds.tiledName || finds.world.any {
			!isOnPhone(it) && (isKnownAs(asTyped, it) && !isOutdone(it, news.searched) || asTyped.begins(nameOf(it)) && lengthOf(it) >= FAMOUS_LENGTH) }
			// The same with a kind of places after it: "eiffel tower restaurant"
			|| question.called.isNotEmpty() && finds.worldSpots.any { NameRanking(question.calledPlainly).isNamed(it) && lengthOf(it) >= TOWN_LENGTH })
	}

	/** The text that the phone's results go by. */
	val searched: String = (own?.searched ?: question.name).trim()

	val isCorrected: Boolean get() = own?.corrected == true

	/** The kind of places that the corrected text is a word for: "sheo shop". */
	private val correctedKind: PlaceKind? = if (isCorrected && question.kind == null) kinds.wanted(searched) else null

	/** What a list of all that has the name is called. */
	private val title: String get() = if (isCorrected) searched else question.name

	private val ranking = NameRanking(searched)

	/** What the places of the world are named after: what was typed, or its corrected spelling where one goes by that and none by the other. */
	private val typed: NameRanking = if (isCorrected && finds.world.none { isKnownAs(asTyped, it) && !isOutdone(it, searched) }
		&& finds.world.any(ranking::isNamed)) ranking else asTyped

	/** What stands before the kind, if all around here know where that is. Up here, since [isWhole] asks for it while the lists below are made. */
	private val calledSpot: SearchResult? by lazy { if (question.calledKind == null) null else knownSpot(question.called) }

	/** Those that may be meant: with "london museums" that is not the London Museum. */
	private val world: List<SearchResult> = finds.world.filter { !typed.begins(it) || isWhole(it) }

	/** The lifts of a station and its ways in and out have its name. They are of use to who asks for one, and else only in the way. */
	private val isDoorMeant = wordsOf(question.name).any { it in DOOR_WORDS }

	private fun withoutDoors(places: List<SearchResult>): List<SearchResult> = if (isDoorMeant) places else places.filterNot(::isDoor)

	private val fitting: List<SearchResult> = (finds.tiled + own?.results.orEmpty().take(own?.fitting ?: 0)
		.filter { isWanted(it) && (it !is KnownPlace || isWhole(it)) }).let { all -> withoutDoors(all).ifEmpty { all } }

	/** What does not have all of the words in its name, and is only for a list that would be empty: the most likely of it first. */
	private val others: List<SearchResult> = withoutDoors(own?.results.orEmpty().drop(own?.fitting ?: 0).filter(::isWanted))
	private val likely: List<SearchResult> = withoutDoors(own?.best.orEmpty().drop(own?.fitting ?: 0).filter(::isWanted))

	/** What the text itself tells the place of: coordinates, a plus code. */
	private val points: List<SearchResult> = own?.results.orEmpty().filter { isWanted(it) && isPoint(it) }

	/**
	 * Those of them that are called just that. "The O2" is no shop of O2: with a "The" typed, those that have one are meant, unless
	 * another one is known: "the strand" is the Strand. And with "canar" nobody is there yet, but on the way to Canary Wharf: Cañar
	 * is in Ecuador.
	 */
	private val named: List<SearchResult> by lazy {
		// A bus stop is called "Leicester Square Station": the station itself has no more than "Leicester Square"
		val hasStation = called.any { isStation(it) && NameRanking(calledName).isNamed(it) }
		val all = fitting.filter { it.location != null && ranking.isNamed(it) && !(hasStation && isStop(it)) && !(question.isKindLast && !isWhole(it))
			&& !isMisspelt(it) }
		val (those, others) = all.partition(::isThe)
		val meant = if (isThe(question.name) && others.none(::isKnown)) those.ifEmpty { all } else all
		val isBegun = meant.isNotEmpty() && fitting.any {
			ranking.begins(it) && it !in all && isNotable(it) && !isNamedAfter(it) && isNear(it.location, around, HERE_METRES) }
		// What the docking station "Imperial College" and the board for Bicester Village are called after is there as well, or in the world
		val (after, own) = meant.partition(::isNamedAfter)
		val things = if (own.isNotEmpty() || isBegun || world.any(typed::isNamed)) own else after
		// Nor is "lond" the name of London in any language that is spoken here. And with "tate" nobody means an estate agent called Tates
		if (isBegun) things.filter { fameOf(it) >= KNOWN_FAME || isNear(it.location, around, HERE_METRES) && !ranking.isNamedAbroad(it)
			&& (ranking.distance(it) == 0 || isNotable(it) || isRoadInShort(it)) } else things
	}

	/** "victoria st" is Victoria Street once the search key tells that it is complete, and not on its way to the station any more. */
	private fun isRoadInShort(place: SearchResult): Boolean = place.objectType == ObjectType.STREET && own?.searched?.endsWith(' ') == true
		&& isRoadAsked

	private val isRoadAsked: Boolean = wordsOf(searched).lastOrNull() in ROADS

	/** The road at Russell Square is on the map as "Russel Square", and who types just that means the square. */
	private fun isMisspelt(place: SearchResult): Boolean = place.objectType == ObjectType.STREET && fameOf(place) == 0 && fitting.any {
		it !== place && isNotable(it) && !ranking.isNamed(it) && isNear(it.location, place.location, SAME_SPOT_METRES)
			&& Misspelling(coreOf(searched), emptySet()).slipsTo(coreOf(it.localeName.orEmpty())) != null }

	/** Those to the letter alone, if one of them is known at all: the Sky Garden is not the Sky Gardens. */
	private val closest: List<SearchResult> by lazy {
		named.filter { ranking.distance(it) == 0 }.takeIf { all -> all.any { isNotable(it) || fameOf(it) >= LEAST_FAME } } ?: named
	}

	/**
	 * What people know around here with nothing more to its name than the text is on its way to, the best known first: Hackney with
	 * "hackn". Empty once something there is called just what was typed.
	 */
	private val begun: List<SearchResult> by lazy {
		if (named.any { isNear(it.location, around, AROUND_METRES) }) {
			emptyList()
		} else {
			val all = fitting.filter { ranking.almostNames(it) && isNotable(it) && !isNamedAfter(it) && isNear(it.location, around, AROUND_METRES) }
			// Stratford is as well known as its station, and the hotel that is called "The Stratford" is not meant
			fun weight(place: SearchResult) = if (!isTown(place)) fameOf(place) else all.filter { NameRanking(place.localeName.orEmpty()).isCalled(it)
				&& isThe(it) == isThe(place) && isNear(it.location, place.location, SAME_AREA_METRES) }.maxOfOrNull(::fameOf) ?: 0
			// "royal alb" is on its way to the Albert Hall before it is to a station by the docks
			if (mostFameBegun >= GREAT_FAME && all.none { isTown(it) || weight(it) >= mostFameBegun - FAR_AHEAD }) emptyList()
				else all.sortedWith(compareBy({ isThe(it) && !isThe(question.name) }, { -weight(it) }, { !isTown(it) }))
		}
	}

	/** How well known the best known place around here is that begins with the text. */
	private val mostFameBegun: Int by lazy {
		fitting.filter { ranking.begins(it) && !isNamedAfter(it) && !isArt(it) && isNear(it.location, around, AROUND_METRES) }.maxOfOrNull(::fameOf) ?: 0
	}

	/** What is looked for most by the name or by one that begins with it, as the maps have it, in the order that the list had with the key. */
	private val known: List<SearchResult> by lazy {
		// Oxford Circus is the station, and not the board there that the article is linked to as well
		finds.known(searched).mapNotNull { place ->
			fitting.filter(place::isAlso).let { all -> all.firstOrNull { !isNamedAfter(it) } ?: all.firstOrNull() }
		}.distinct()
	}

	/** What may be one of a chain: no part of a town, and no stop. */
	private val shops: List<SearchResult> by lazy {
		val isOther = isThe(question.name) && named.isNotEmpty() && named.all(::isThe)
		fitting.filter { result -> ranking.begins(result) && (!isOther || isThe(result))
			&& result.`object` is Amenity && !isTown(result) && !isStation(result) && !isStop(result) }
	}

	/** A chain, and its places around here. [isEarly]: the maps are still at work, and all that is known by now is that there are many of these. */
	private class Brand(val name: String, val places: List<SearchResult>, isEarly: Boolean = false) {
		val isLarge = isEarly || places.size >= MANY
	}

	/** The brand by that name. */
	private val brand: Brand? by lazy {
		ofOneBrand(shops, ranking, LEAST_CHAIN)?.let { (name, places) -> Brand(name, places) } ?: earlyBrand(searched)
	}

	/** The same by what stands before a kind of places: "Hilton hotel". */
	private val brandCalled: Brand? by lazy {
		val name = NameRanking(calledName)
		ofOneBrand(called, name, LEAST_CHAIN)?.let { (brand, places) -> Brand(brand, places) }
			// Hackney is a part of London before it is on its way to Hackney Light and Power
			?: earlyBrand(calledName)?.takeIf { !isStationAsked && (name.isNamed(it.name)
				|| name.leads(it.name) && finds.known(calledName).none { place -> name.isNamed(place) }) }
	}

	private fun earlyBrand(name: String): Brand? =
		if (finds.found?.finished == true || finds.tiled.isNotEmpty()) null else finds.chain(name)?.let { Brand(it, emptyList(), isEarly = true) }

	/**
	 * The places around here that everybody knows, by Wikipedia and by the map itself, if they go by just what was typed or
	 * begin with it: "british" is the museum, "st pauls" the cathedral. As the phone has them, if it does.
	 */
	private val sights: List<Sight> by lazy {
		// The article on a chain has the place of its head office. And "Monument station" is the station that is called Monument
		val isManyShops = isBrand && brand?.isLarge == true
		val told = sightsFor(typed, fitting + called, world.filterNot(::isReplaced)).filterNot { it.isNamed && isManyShops }
		// "Paddington station" is the one that is called London Paddington, and "city hall" the one that is a city hall still
		fun isNamed(place: SearchResult) = place in named || place in called && NameRanking(calledName).let { it.isNamed(place) || isStation(place) && it.begins(place) }
		val isThere = named.any { it.`object` is Amenity && !isOnlyArticle(it) && fameOf(it) >= KNOWN_FAME }
		val famous = (fitting + called).distinct().filter { place -> (fameOf(place) >= SIGHT_FAME || isAirport(place)) && isNear(place.location, around, HERE_METRES)
			&& !isOfChain(place) && !isNamedAfter(place) && !(isThere && isOnlyArticle(place))
			&& (isNamed(place) || ranking.leads(place) && !isArt(place) && !isAside(place)) && told.none { it.result === place || isSame(it.result, place) } }
		val all = (told + famous.sortedByDescending(::fameOf).map { Sight(it, isNamed(it)) }).filter { it.isNamed || !isExact }
		// Charing Cross is a station before it is the point that distances are measured from, which the phone knows nothing of
		fun isPlace(sight: Sight) = isTown(sight.result) || sight.result.`object` is Amenity
		// And St Pancras is one before it is the part of London around it: there is far more to say on that
		fun isAround(sight: Sight) = isTown(sight.result) && all.any { (it.isNamed || !sight.isNamed) && it.length > sight.length * FAR_LONGER
			&& isStationOf(it.result, sight.result) }
		all.sortedWith(compareBy({ !it.isNamed }, { isPast(it.result) }, { isAround(it) }, { !isPlace(it) }, { !isAlmostTown(typed, it.result) }))
	}

	/** With "the crown" typed, and pubs called The Crown around here, nobody means the Crown Jewels. */
	private val isExact: Boolean by lazy { isThe(question.name) && named.any(::isThe) }

	/** The Scala Theatre, which is gone, was once called the Prince of Wales Theatre, and by now there is another one by that name. */
	private fun isReplaced(place: SearchResult): Boolean = isPast(place) && !typed.isNamed(nameOf(place))
		&& named.any { ranking.isCalled(it) && isNotable(it) && !isPast(it) && isNear(it.location, place.location, AROUND_METRES) }

	/** "isling" is Islington, and not the Islington Libraries, though there is more to say on those. */
	private fun isAlmostTown(name: NameRanking, place: SearchResult): Boolean = isTown(place) && name.almostNames(place)

	/**
	 * It has the text only in another of its names, where something else that is known around here has it as much in its own: "swiss" is
	 * Swiss Cottage, and not the Swiss Re Building, which is 30 St Mary Axe now, and North Greenwich a station, though the O2 was once called
	 * North Greenwich Arena. But "big" is Big Ben, not Biggin Hill.
	 */
	private fun isAside(place: SearchResult): Boolean = !ranking.fits(place.localeName.orEmpty()) && !ranking.isNamed(place)
		&& ownNames.any { !ranking.leads(place) || ranking.leads(it) || ranking.isNamed(it) }

	/** What known places around here that begin with the text are called on the map. */
	private val ownNames: List<String> by lazy {
		fitting.filter { ranking.begins(it.localeName.orEmpty()) && isNotable(it) && isNear(it.location, around, AROUND_METRES) }
			.map { it.localeName }
	}

	/** One of the many shops of a chain is no sight, though the article on the chain is linked to it. */
	private fun isOfChain(place: SearchResult): Boolean = brand?.let { it.isLarge && place in it.places } == true

	/**
	 * The one of these that is meant: of several that only begin with it none is, unless one is known far better. And none either
	 * if something else around here that is known goes by just the name, or a chain does: "victoria" is no museum.
	 */
	private val sight: SearchResult? by lazy {
		val first = sights.firstOrNull()
		val (told, famous) = sights.partition { it.isTold }
		val towns = told.filter { isTown(it.result) }
		val townSight = towns.firstOrNull { isAlmostTown(typed, it.result) } ?: towns.singleOrNull()
		val town = townSight?.result
		when {
			first == null -> null
			// The opera house is called Covent Garden as well, but there is a Covent Garden that has no other name. And Kew Gardens are the
			// Royal Botanic Gardens, which are looked for far more than the station by that name
			first.isNamed -> asItIsNow(first.result).takeIf { first.isTold || ranking.isCalled(first.result) || first.result !in named
				|| named.none { isKnownHere(it) && ranking.isCalled(it) && fameOf(first.result) - fameOf(it) < FAR_AHEAD } }
			isBrand || isHalfWord(first.result) -> null
			// The cathedral itself goes by "St Paul's" on the map
			named.any { it !== first.result && isKnownHere(it) && !(first.isTold && isSmallPart(it)) && !(town != null && isStationOf(it, town))
				&& !isOutshone(it, first.result) } -> null
			// There is as little to say on the Tooting Bec Lido as on the station Tooting Bec
			isMinor(first.result) && named.any { isNotable(it) && isNear(it.location, around, HERE_METRES) } -> null
			// St Pancras is a station before it is the part of London around that, as in the order of these
			town != null && first.isTold && isStationOf(first.result, town) -> asItIsNow(first.result)
			// Kingston upon Thames before Kingston University. But "harro" is more often on its way to Harrods than to Harrow
			town != null -> town.takeIf { townSight.fame == 0 || mostFameBegun - townSight.fame < WELL_AHEAD }
			// Camden Market Hall is in Camden Town
			!first.isTold && this.town != null -> null
			// The pavilion that has "Lord's" in its name is at Lord's, and what is there is the cricket ground
			!first.isTold && named.any { isAt(it, first.result) } -> fitting.filter { (it in named || ranking.leads(it)) && !isNamedAfter(it)
				&& isAt(it, first.result) }.let { all -> all.filterNot(::isOnlyArticle).ifEmpty { all.filter { it in named } } }.maxByOrNull(::fameOf)
			// "vict" is Victoria before it is the Victoria and Albert Museum
			begun.any { fameOf(it) >= SIGHT_FAME } -> null
			// And with "oxford ci" the station is meant, and not the junction that it is called after
			first.isTold && first.length < FAMOUS_LENGTH && !isTown(first.result) && begun.isNotEmpty() -> null
			told.size == 1 && famous.all { fameOf(it.result) < fameOf(first.result) } -> asItIsNow(first.result)
			else -> sights.map { it.result }.sortedByDescending(::fameOf).let { all ->
				all[0].takeIf { all.size == 1 || fameOf(all[0]) - fameOf(all[1]) >= FAR_AHEAD }
			}
		}
	}

	/**
	 * Hampton Court is a palace before it is a few houses in another part of London, which nobody has written about. But who types a
	 * "road" means the road.
	 */
	private fun isOutshone(street: SearchResult, sight: SearchResult): Boolean = street.`object` is Street && fameOf(street) == 0
		&& fameOf(sight) >= GREAT_FAME && !isRoadAsked

	/** There is a Globe around the corner from where the Globe Theatre was, and a station by the name of the Crystal Palace, which burned down. */
	private fun asItIsNow(sight: SearchResult): SearchResult {
		if (!isPast(sight)) {
			return sight
		}
		val name = NameRanking((sight.`object` as? OnlinePlace)?.name ?: sight.localeName.orEmpty())
		return (fitting + called).filter { !isPast(it) && isNotable(it) && (it in called || name.isNamed(it))
			&& isNear(it.location, sight.location, SAME_SPOT_METRES) }
			.minWithOrNull(compareBy({ !isTown(it) }, { !isStation(it) }, { -fameOf(it) })) ?: sight
	}

	/** It has an article of its own, and is where the other is. */
	private fun isAt(place: SearchResult, other: SearchResult): Boolean = fameOf(place) > 0 && isNear(place.location, other.location, SAME_SPOT_METRES)

	/**
	 * A place of the world that is meant before any around here: "paris" is the city, not the hairdresser, and "eiffel"
	 * the tower. Unless there is one around here that is as well known: "victoria" is the station, not a state of Australia.
	 * And with a Costa on each corner "costa" is not on its way to Costa Rica.
	 */
	private val lead: SearchResult? by lazy {
		// "Paris hotel" is no name any more once it is one in Paris
		val far = world.filter { !isOnPhone(it) && (if (typed.isNamed(it)) !question.isKindLast || isName else typed.begins(nameOf(it))) }
		val first = far.firstOrNull()
		val isNamed = first != null && typed.isNamed(first)
		// In the order in which people mean them: La Rambla is in Barcelona, though there is more to say on a rock of that name
		val best = if (isNamed) far.filter(typed::isNamed).let { all -> all.filterNot(::isPast).ifEmpty { all } }
			.withIndex().maxByOrNull { (i, place) -> weightOf(place) / (1 + i * LESS_BY_PLACE) }?.value else first
		when {
			best == null || lengthOf(best) < (if (isNamed) TOWN_LENGTH else FAMOUS_LENGTH) || town != null -> null
			isBrand || !isNamed && (brand != null || isHalfWord(best) || named.any { isNear(it.location, around, CLOSE_METRES) }) -> null
			sights.any { it.isNamed || !isNamed } -> null
			isNamed && isOutOfTheWay(best) -> null
			// UCH is a hospital here before it is a town in the Punjab
			isNamed && weightOf(best) < LEAST_WEIGHT && named.any { fameOf(it) >= LEAST_FAME && isNear(it.location, around, HERE_METRES) } -> null
			fitting.any { place -> (if (isNamed) place in named else ranking.begins(place)) && isNear(place.location, around, HERE_METRES)
				&& !isNamedAfter(place) && (isTown(place) && !isBoundary(place) || isStation(place) || fameOf(place) >= SIGHT_FAME) && !isSame(place, best) } -> null
			else -> best
		}
	}

	/** "strat" is on its way to Stratford, and not the name of a hotel in Las Vegas. */
	private fun isOutOfTheWay(place: SearchResult): Boolean = !isTown(place) && !isNear(place.location, around, HERE_METRES) && begun.isNotEmpty()

	/** Of those called just that the one that is meant, if one is. One that nobody knows is not, where another of them is known. */
	private val main: SearchResult? by lazy {
		if (chain != null) null else ranking.onlyMatch(closest)?.takeIf { isKnown(it) || named.none(::isKnownHere) }
			?: mainOf(closest.filterNot(::isAfterRoad))
	}

	/** The football ground out in Dagenham that is called Victoria Road, where forty streets are: nobody means that one more than another. */
	private fun isAfterRoad(place: SearchResult): Boolean = isAnyRoad && fameOf(place) < SIGHT_FAME && typesOf(place).isNotEmpty()
		&& !isTown(place) && !isStation(place)

	private val isAnyRoad: Boolean by lazy {
		isRoadAsked && named.filter { it.objectType == ObjectType.STREET }.let { it.isNotEmpty() && isManyStreets(inOrder(it)) }
	}

	/**
	 * The part of town that has more to its name, where nothing known is called just that: Camden Town with "camden", though there is a
	 * bar. All else that is known by such a name has to be in it: with "high" High Barnet is not meant, but one of the High Streets may be.
	 * And what is far away and called just that is no better known: Camden in New Jersey is not, but nobody means Boston Manor with "boston".
	 */
	private val town: SearchResult? by lazy {
		if (isBrand || isChainBegun || ofOneName(shops, ranking, LEAST_CHAIN) != null || named.any(::isKnownHere)) {
			null
		} else {
			val all = fitting.filter { ranking.leads(it) && (isPartOfTown(it) || isNotable(it)) && isNear(it.location, around, AROUND_METRES) }
			all.firstOrNull(::isPartOfTown)?.takeIf { first -> all.all { isNear(it.location, first.location, AREA_METRES) }
				&& all.maxOf(::fameOf) >= (named.maxOfOrNull(::fameOf) ?: 0) }
		}
	}

	/**
	 * The same while its first word is typed: Covent Garden with "cove", and Camden Town with "camde". Only where all else that is known
	 * and begins so is in that part of town: of Greenwich and Green Park neither is more likely than the other with "gree".
	 */
	private val townBegun: SearchResult? by lazy {
		if (isBrand || isChainBegun || begun.isNotEmpty() || named.any(::isKnownHere)) {
			null
		} else {
			val all = fitting.filter { ranking.begins(it) && !isNamedAfter(it) && (isPartOfTown(it) || isNotable(it))
				&& isNear(it.location, around, AROUND_METRES) }
			all.firstOrNull(::isPartOfTown)?.takeIf { first -> all.all { isNear(it.location, first.location, AREA_METRES) } }
		}
	}

	/** Moorfields is a street, and what people look for is the eye hospital. */
	private val hospital: SearchResult? by lazy {
		if (named.isEmpty() || named.any { it.`object` !is Street || fameOf(it) > 0 }) null
		else fitting.filter { isHospital(it) && ranking.leads(it) && isNear(it.location, around, AROUND_METRES) }.maxByOrNull(::fameOf)
	}

	/** What most people mean by the name. */
	private val best: SearchResult? by lazy { sight ?: town ?: hospital ?: main }

	/** The text is surely for a place that people know: then it is no word for a kind of places, nor for a brand that few have heard of. */
	private val isPlaceMeant: Boolean get() = lead != null || there != null || best?.let(::isNotable) == true

	/** The one of them at hand, if the others are far away. Not what has that for another name, where something has it for its own. */
	private val nearest: SearchResult? by lazy { if (chain != null) null else nearestOf(named.filter(ranking::isCalled).ifEmpty { named }) }

	/** The name is that of a chain. But Hoxton is a part of London before it is one of three hotels. */
	private val isBrand: Boolean get() = brand?.let { brand -> ranking.isNamed(brand.name) && (brand.isLarge
		|| named.none { isPartOfTown(it) && ranking.isCalled(it) && isNear(it.location, around, AROUND_METRES) }) } == true

	/** Or its first words, with shops of that chain all around: "marks and" is not on its way to Marks Gate. */
	private val isChainBegun: Boolean get() = brand?.let { it.isLarge && ranking.leads(it.name) } == true

	/** "Burger King" and "pizza ex" are shops of that name, and neither burgers near a King nor pizza in Exeter. */
	private val isOfBrand: Boolean get() = question.isMaybeName && !question.isByComma && brand != null

	/** What was typed ends within a word of its name, and something around here has that as a word: a "green" is not Greenwich. */
	private fun isHalfWord(place: SearchResult): Boolean =
		!ranking.leads(place) && !ranking.isNamed(place) && fitting.any { it in named || ranking.leads(it) }

	/** What a place of the kind is to be called, spelled as it was found: "paddington" of "paddigton station". */
	private val calledName: String = question.called.let { name ->
		if (isCorrected && name.isNotEmpty()) searched.split(' ').take(name.split(' ').size).joinToString(" ") else name
	}

	/** "Leicester Square station" is a station that is called "Leicester Square". Those called just that first. */
	private val called: List<SearchResult> by lazy {
		val kind = question.calledKind
		if (kind == null) {
			emptyList()
		} else {
			val name = NameRanking(calledName)
			val alone = finds.called?.run { results.take(fitting) }.orEmpty().filter(::isWanted)
			val all = (fitting + others + alone).filter { result ->
				val place = result.`object` as? Amenity
				when {
					place == null || place.location == null -> false
					// "London Victoria" is Victoria station
					isStationAsked -> (kind.accepts(place) || isStation(result)) && name.fits(result)
					else -> {
						// A "Hilton hotel" is one of that brand, whatever else it is called
						val isOfBrand = name.begins(place.getAdditionalInfo(Amenity.BRAND).orEmpty())
						(isOfBrand || name.fits(result)) && (kind.accepts(place) || (isOfBrand || name.isNamed(result)) && kind.isLike(place)
							// And a "Boots store" is a pharmacy
							|| isOfBrand && kind.isAnyShop && !isNamedAfter(result))
					}
				}
			}.distinctBy { it.`object` }
			// Where most have the name over the door, what has another there is no more than owned by the chain
			val those = all.filter { name.fits(it.localeName.orEmpty()) }
			val meant = if (isStationAsked || those.size < LEAST_CHAIN || those.size * 2 < all.size) all else those
			// The Monmouth Coffee Company before a bakery called Monmouth. Of one place that is there twice the phone has the better one first
			meant.sortedWith(compareBy({ !isStationAsked && !ranking.begins(it) }, { !name.isNamed(it) },
				{ if (isStationAsked) 0 else (distanceTo(it) / SAME_PLACE_METRES).toInt() }))
				// A "Shell garage" repairs nothing. But a "Hackney supermarket" is none of the charging stations called Hackney Light and Power
				.ifEmpty { ofOneBrand(alone, name, MANY)?.second.orEmpty().takeIf { alone.none { isPartOfTown(it) && name.isNamed(it) } }.orEmpty() }
		}
	}

	private val isStationAsked: Boolean get() = question.calledKind?.let { STATIONS.any(it::mayBe) } == true

	/** A chain goes by what stands before the kind. */
	val isChainCalled: Boolean get() = brandCalled != null

	/** Something of the kind is called so: see [Question.called]. */
	val isCalledSo: Boolean get() = called.isNotEmpty()

	/**
	 * What stands before the kind, if the phone is to be asked for that alone as well. "Soho restaurants" are restaurants in Soho, if none
	 * is called so. And the phone wants a "Greggs bakery" to be one by both words, where most shops of Greggs are on the map for fast food,
	 * and no Lego there is called a "store".
	 */
	val nameAlone: String? by lazy {
		val kind = question.calledKind
		// "Pubs Victoria Park" are pubs
		val isAsked = kind != null && !question.isManyFirst && when {
			// With "leicester square stati" the phone finds what has that in its name, and that station is called "Leicester Square"
			isStationAsked -> called.none { isStation(it) }
			isChainCalled -> kind.isWide
			else -> !isWholeName
		}
		if (isAsked) calledName.split(' ').dropWhile(::isPraise).joinToString(" ").ifEmpty { null } else null
	}

	/** Something goes by all of the text, not only what has its name from something else. */
	private val isWholeName: Boolean get() = finds.tiled.any(typed::begins) || world.any { typed.isNamed(it) && isSurelyWhole(it) }
		|| fitting.any { ranking.begins(it) && !isNamedAfter(it) && isWhole(it) }

	/**
	 * A place that is called so may be meant, or whose name begins so: with "covent garden hotels" the Covent Garden Hotel is not, nor the
	 * London Museum with "london museums". But with "camden markets" that is Camden Market.
	 */
	private fun isWhole(place: SearchResult): Boolean {
		// All know Soho, and few the shop there that is called Soho Food & Wine: with "soho food" that is not meant. What has an article is
		if (calledSpot != null && place.`object` !is OnlinePlace && !isNotable(place) && !ranking.isNamed(place)) {
			return false
		}
		// The phone looks for a "Soho theatre" where it knows of no "Soho theatres"
		val name = if (place.`object` is OnlinePlace || searched.equals(question.name.dropLast(1), ignoreCase = true)) typed else ranking
		return !question.isMany || name.beginsToTheLetter(place)
			|| question.isManyAsOne && name.isNamed(place) && isNear(place.location, around, HERE_METRES)
	}

	/** A place of the world by such a name is that one: it is around here, or of a kind that each town has one of, as Boston University. */
	private fun isSurelyWhole(place: SearchResult): Boolean =
		isNear(place.location, around, HERE_METRES) || !question.isAnyOfMany && lengthOf(place) >= TOWN_LENGTH

	/**
	 * Whether a place of the world that is called all of the text is meant, and not the kind around the [spot] that stands before it. A
	 * Gatwick Hotel is in Melbourne, and who types that here looks for one at Gatwick. Nor is a "Paris hotel" the one in Las Vegas.
	 */
	private fun isMeantBefore(spot: SearchResult?): Boolean = world.any { place ->
		typed.isNamed(place) && (spot == null || isSurelyWhole(place) || when {
			isNear(spot.location, around, HERE_METRES) -> !isNotable(spot)
			// "Bath Spa" is the station of Bath
			isNear(place.location, spot.location, SAME_TOWN_METRES) -> true
			question.isAnyOfMany && spot.`object` is OnlinePlace -> weightOf(place) >= weightOf(spot)
			else -> true
		})
	}

	/**
	 * Whether the kind is wanted around the [spot] that stands before it. Not if one of the kind has that name, unless many are asked for or
	 * all of a part of town goes by it: with "rio cinema" nobody is on the way to Rio, but there may well be a restaurant that is called "Soho".
	 */
	fun isToBeAt(spot: SearchResult): Boolean {
		val alone = nameAlone?.takeIf { !isStationAsked } ?: return false
		val name = NameRanking(alone)
		val isPlace = isTown(spot) || isNotable(spot) || isWellKnown(spot) || spot.`object` is OnlinePlace
			|| spot.objectType == ObjectType.STREET && ' ' in alone
		val isSpot = name.isNamed(spot) && isPlace || name.leads(spot) && isPartOfTown(spot)
		// The University Hospital Lewisham is the one that people call Lewisham hospital. But Leicester Square has three cinemas that are known
		val isOneKnown = !question.isMany && question.calledKind?.let { kind -> !kind.isSold && COMMON.none(kind::mayBe) } == true
			&& spotsOf(called) == 1 && called.count(::isWellKnown) == 1
		// Gatwick Airport is what is meant by that, and not the airports around it
		val isThat = typed.isNamed(spot) || ranking.isNamed(spot)
		return isSpot && !isThat && !isChainCalled && !isOneKnown && !isMeantBefore(spot) && called.none { it.`object` == spot.`object` }
			&& (called.none(name::isNamed) || isNear(spot.location, around, HERE_METRES) && isNotable(spot) && (isTown(spot) || question.isMany))
	}

	/** The name of a chain that was typed, or its beginning, or of the places of that name around another place. */
	val chain: Chain? by lazy {
		if (isChoosing || correctedKind != null || !isOfBrand && !isCalled && (question.kind != null || isName) || question.isByComma && lead != null) null
		else chainAtSpot() ?: chainByName()
	}

	private val spots: List<SearchResult> by lazy { findSpots().ifEmpty(::farSpots) }

	/** A street in another town that nobody here knows: "parking via toledo napoli". Of several that go by it as well each may be meant. */
	private fun farSpots(): List<SearchResult> {
		val first = finds.farSpots.firstOrNull()?.takeIf { !isSpotMeant } ?: return emptyList()
		return finds.farSpots.filter { it === first || it.match.fit.isSure && it.match.compareTo(first.match) == 0 }.take(MOST_SPOTS).map { it.result }
	}

	/** "Bank station" is a station, not a bank near one. */
	private val isCalled: Boolean by lazy { question.kind != null && called.any(NameRanking(calledName)::isNamed) }

	/**
	 * "Park Güell" is no park near a Güell: there is a place that goes by all of it, around there or in the world, and what
	 * follows the kind is none that is known. The museums of London are meant with "museum london", though Ontario has one
	 * that is called just that.
	 */
	val isName: Boolean by lazy {
		question.isMaybeName && !question.isByComma && (isCalled || isOfBrand
			|| if (question.isKindLast) finds.tiled.any(typed::begins) || isMeantBefore(spots.firstOrNull())
			else (finds.tiled.any(typed::begins) || world.any(typed::isNamed))
				&& (question.kind == null || !isSpotKnown || !NameRanking(question.where).isNamed(spots[0])))
	}

	/** The same once nothing can change it: what follows the kind may still turn out to be known. */
	val isSurelyName: Boolean get() = isName && (isCalled || isOfBrand || question.kind == null || question.where.isEmpty() || finds.spots?.finished == true)

	/** Where the places of the kind may be meant to be near to, the first most likely. */
	val spotPlaces: List<SearchResult> get() = if (isName) emptyList() else spots

	/** The first of these is known, and not just any place of that name: "Paris" of the restaurants in Paris is no hairdresser. */
	val isSpotKnown: Boolean get() = spots.firstOrNull()?.let { it.`object` is OnlinePlace || isWellKnown(it) } == true

	/**
	 * Nothing that is known here goes by all of the text: not on the phone, nor in the tiles of the map, nor at Wikipedia. Then it may be an address, or a place that few
	 * people have heard of, anywhere in the world. A kind of places is an answer, also a misspelt one, unless it is only a guess that one is meant.
	 */
	val isUnknown: Boolean by lazy {
		when {
			points.isNotEmpty() || isLine || isKindMisspelt || question.isPostcode || question.isNearMe -> false
			question.isAddress -> finds.atSpot.isEmpty()
			finds.online.any { (it.`object` as OnlinePlace).isPostcode } -> false
			// "Via Toledo restaurants" and "restaurants Via Toledo" are those there
			isManyAsked || question.kind != null && !isKindUnsure -> false
			// What goes by a line of an address is none, as long as nobody knows of the town that this is in
			finds.tiled.isNotEmpty() || finds.atSpot.isNotEmpty() && finds.spot != null || chain != null || brand != null || world.any(typed::fits) -> false
			isElsewhere -> true
			// Another spelling is a guess as well, but one of a place that all know is a good one
			(fitting + called).any { it.objectType != ObjectType.SUGGESTION && (!isCorrected || isNotable(it)) } -> false
			else -> isCorrected || isSpotMeant || likely.none { ranking.answers(it) && !ranking.isOtherAddress(it) }
		}
	}

	/** The text says that it is in a town far away, and nobody has found it there by now: with "starbucks vienna" none of those around here is meant. */
	private val isElsewhere: Boolean get() = question.kind == null && question.what.isNotEmpty() && finds.atSpot.isEmpty() && isSpotKnown
		&& spots[0].let { isTown(it) && !isNear(it.location, around, AROUND_METRES) }

	/** The same for where the places of a kind are to be: that has to be known before these can be looked for. */
	val isSpotUnknown: Boolean get() = !isChoosing && !question.isAddress && !isFarSure && spots.isEmpty()
		&& (if (question.kind != null) question.where.isNotEmpty() && !isName else isManyAsked && called.isEmpty())

	/** Many of a kind are wanted, and no place that is called so. */
	private val isManyAsked: Boolean get() = question.isManyFirst || (question.kind == null || question.isNameFirst) && question.isMany && !question.isManyAsOne

	/** The kind may be no more than the first word of a name: nobody knows where the rest of the text would be. */
	private val isKindUnsure: Boolean get() = question.isUnsure || (question.isGuess || question.isMaybeName) && question.where.isNotEmpty() && (spots.isEmpty() || isSpotOff)

	/** All that was found for where it is to be is hardly what was typed: Arnos Grove for the "auronzo" of "rifugio auronzo". */
	private val isSpotOff: Boolean get() = finds.spots?.let { it.corrected && !Misspelling(wordsOf(question.where), emptySet()).isCloseTo(wordsOf(it.searched)) } == true

	/** Which of the [rows] do not have the name: those from there on. */
	var onlineAt = 0
		private set

	/** Before which of the [rows] the one for the [chain] stands: after what the search key takes, as the university that is called Goldsmiths. */
	val chainAt: Int by lazy {
		val taken = if (chain == null) null else (choose(Online.OFF) as? Choice.Open)?.result
		if (taken != null && taken === rows.firstOrNull()) 1 else 0
	}

	/**
	 * What the text gives the spot of goes first, and a postcode, after what is at an address with one; then the kind of places
	 * that was meant, near to what was said; then a town or a sight that most people mean by the name, and what goes by just the
	 * name; the nearest of the kind; what has the name around there, and what the phone found by it; what else there is in the
	 * world and online. What the phone found without the name is only for a list that would be empty.
	 */
	val rows: List<SearchResult> get() = made.all

	/** There is nothing but the row for a kind that has just begun: what the list had before may well be better. */
	val isJustBegun: Boolean get() = rows.singleOrNull()?.let { it === begunRow } == true

	/**
	 * "Soho r" may be on its way to the restaurants in Soho: their row comes with the first letter, if people around here know where that is.
	 * With each letter it stands higher, and once half of the word is there it is what is asked for: see [TypedSearch.foresee].
	 */
	private val begunRow: SearchResult? by lazy {
		question.begunKind?.takeIf { !isChoosing && chain == null }?.let { kind ->
			knownSpot(question.begun)?.let { words.rowOf(kind, question, it) } }
	}

	/** What all around here know by that name: Soho, or Victoria station. */
	private fun knownSpot(name: String): SearchResult? {
		val called = NameRanking(name)
		return if (name.length < LEAST_SPOT) null else finds.known(spelledOut(name)).firstOrNull { isNear(it.location, around, AROUND_METRES)
			&& (called.isNamed(it) && isNotable(it) || called.leads(it) && isTown(it)) }
	}

	/** The [rows], and among them the places that have a row above the list: the search key takes what it would take without that. */
	private val whole: List<SearchResult> get() = made.whole

	private val made: Rows by lazy {
		val rows = Rows()
		val (codes, places) = finds.online.partition { (it.`object` as OnlinePlace).isPostcode }
		points.forEach(rows::add)
		if (question.isAddress) {
			finds.atSpot.take(MOST_AT_ADDRESS).forEach(rows::add)
		}
		// "Trattoria maro firenze" is none of the restaurants around here, even if nobody knows of just that
		if ((isFarMeant || question.isUnsure) && isUnknown) {
			farAway.forEach { rows.add(it.result) }
		}
		codes.forEach(rows::add)
		ofStreet?.let(rows::add)
		if (!isChoosing) {
			guessedKind()?.let { rows.add(words.rowOf(it, question)) }
			question.kind?.takeIf { question.isGuess && !question.isNameFirst && question.where.isEmpty() && isNoName }?.let { rows.add(words.rowOf(it, question)) }
			question.kind?.takeIf { question.where.isNotEmpty() }?.let { kind ->
				// The museums in London are not those near its airport at Stansted
				val asked = NameRanking(question.where)
				val town = spotPlaces.firstOrNull()?.takeIf { reachOf(it) != null && asked.isNamed(it) }
				spotPlaces.filter { town == null || it === town || asked.isNamed(it) }.forEach { rows.add(words.rowOf(kind, question, it)) }
			}
		}
		lead?.let(rows::add)
		knownEnd?.let(rows::add)
		if (!isName) {
			if (!question.isNameFirst) {
				finds.nearest.forEach(rows::add)
			}
			if (!question.isAddress) {
				finds.atSpot.forEach(rows::add)
			}
		}
		// Kingston in Jamaica comes after what is Kingston around here, and the tube station "St. Paul's" after the cathedral. Of many a High
		// Street the nearest comes first
		val (here, elsewhere) = named.sortedWith(compareBy({ isNamedAfter(it) }, { sights.isNotEmpty() && isMinor(it) }, { ranking.distance(it) },
			{ if (isNotable(it) && !isAfterRoad(it)) 0.0 else distanceTo(it) })).partition { isNear(it.location, around, HERE_METRES) }
		// Of those that have the name somewhere the best known first, but the shops of a chain by where they are
		val famous = if (chain != null) emptyList() else fitting.sortedByDescending(::fameOf)
			.filter { fameOf(it) >= (if (ranking.begins(it)) SIGHT_FAME else GREAT_FAME) && !isArt(it) && !isAside(it) && !isNamedAfter(it)
				&& ranking.fitsByName(it) }
		// "cove" is the beginning of Covent Garden, if nobody knows what is called just that
		val early = if (question.name.length > MOST_EARLY_LETTERS || named.isEmpty() || named.any(::isKnown)) emptyList()
			else listOfNotNull(townBegun) + famous.filter(ranking::begins).take(MOST_EARLY)
		// "heathr" is the airport before it is a shop for train tickets to it
		val notable = if (chain != null || named.isNotEmpty()) emptyList()
			else fitting.filter { ranking.begins(it) && isNotable(it) && !isAside(it) && !isNamedAfter(it) && isNear(it.location, around, AROUND_METRES) }
				.sortedBy { if (isAirport(it)) 0 else if (isTown(it)) 1 else if (isStation(it)) 2 else 3 }
		// The next shop of a chain, whether it is a "Tesco" or a "Tesco Express". But the O2 is there as well with "o2"
		val branches = chain?.places.orEmpty().takeIf { finds.spot == null }.orEmpty()
		val noBranch = if (chain == null) null else fitting.filter { fameOf(it) >= SIGHT_FAME && ranking.begins(it) && !isArt(it) && !isNamedAfter(it)
			&& it !in branches && isNear(it.location, around, AROUND_METRES) }.maxByOrNull(::fameOf)
		// Trafalgar Square was once a name of the station Charing Cross as well
		val namesakes = sights.filter { it.isNamed }.map { it.result }.let { all -> all.filter { it === best || typed.isCalled(it) }.ifEmpty { all } }
		// "coop" is Co-op Food, though the phone finds none of its shops by that, and no school of the Coopers
		val brandRow = if (brand != null || named.isNotEmpty()) null else finds.chain(searched)?.let { name -> fitting.firstOrNull { isBrandRow(it) && it.localeName == name } }
		// With "camden" Camden Market comes before a bar on the edge of London that is called Camden
		fun isAtHand(place: SearchResult) = isNotable(place) && !isAfterRoad(place) || distanceTo(place) <= AT_HAND_METRES
		val (close, farther) = here.partition(::isAtHand)
		val meant = listOfNotNull(best) + namesakes + early + listOfNotNull(nearest?.takeIf(::isAtHand), noBranch, brandRow) + branches + close +
			known.filterNot { isAfterRoad(it) || isExact && it !in named && !isThe(it) } + farther + (if (here.any(::isNotable)) emptyList() else elsewhere) +
			listOfNotNull(there.takeIf { called.isEmpty() }) + begun +
			sights.sortedByDescending { weightOf(it) }.map { it.result } + called + listOfNotNull(there, if (chain != null) null else townBegun)
		val maybe = if (isChoosing) null else mistypedKind()?.let { words.rowOf(it, question) }
		val far = finds.world.firstOrNull { it !== lead && !isOnPhone(it) && typed.begins(nameOf(it)) && lengthOf(it) >= FAMOUS_LENGTH }
		// "coop" is Co-op Food, and not a cooperative's office
		val hasBrand = fitting.any(::isBrandRow)
		// Tickets for the Heathrow Express come before the Holiday Inn Express at Heathrow
		val isBegunByOthers = fitting.any { ranking.begins(it) && !isNamedAfter(it) }
		// A stop that has the text somewhere in its name comes after all that has it in front
		val (stops, things) = fitting.filter { it.objectType != ObjectType.SUGGESTION && !(isPlaceMeant && isTypeRow(it)) }
			.sortedWith(compareBy({ hasBrand && it.`object` is AbstractPoiType }, { isFarByOtherName(it) }))
			.partition { isNamedAfter(it) && (isBegunByOthers || !ranking.begins(it)) }
		(meant + listOfNotNull(maybe) + famous.take(MOST_FAMOUS) + notable.take(MOST_KNOWN) + listOfNotNull(far) + elsewhere + things)
			.distinct().take(MOST_BY_NAME).forEach(rows::add)
		// What only another name of a place begins with is not meant where something around here has the name
		finds.world.filter { it !== lead && !(isOnPhone(it) && fitting.isNotEmpty()) && (question.where.isEmpty() || typed.fits(it))
			&& (typed.isNamed(it) || typed.begins(nameOf(it)) || named.isEmpty() && chain == null) }
			.sortedWith(compareBy({ isPast(it) }, { typed.distance(it) })).take(MOST_OF_WORLD).forEach(rows::add)
		stops.take(MOST_STOPS).forEach(rows::add)
		own?.asTyped.orEmpty().filter(::isWanted).take(MOST_AS_TYPED).forEach(rows::add)
		places.forEach(rows::add)
		(farAway + farCalled).forEach { rows.add(it.result) }
		// Another spelling is worth a row where nothing goes by this one
		if (named.isEmpty() && called.isEmpty() && finds.world.none(typed::isNamed)) {
			fitting.filter { it.objectType == ObjectType.SUGGESTION }.forEach(rows::add)
		}
		onlineAt = rows.all.size
		if (question.isNameFirst && isNoName) {
			rows.add(words.rowOf(question.kind!!, question))
			finds.nearest.forEach(rows::add)
		}
		if (rows.all.isEmpty() && above.isEmpty()) {
			likely.take(MOST_OTHERS).forEach(rows::add)
		} else if (question.kind == null && named.isEmpty() && called.isEmpty() && finds.world.none(typed::isNamed)) {
			// The engine took each word for something: "sculptures in soho". But the Golden Gate Bridge is no bridge near a Golden Gate
			likely.filter(ranking::answers).take(MOST_OTHERS).forEach(rows::add)
		}
		begunRow?.let { row ->
			val letters = question.name.length - question.begun.length - 1
			if (rows.insert(row, min(BEGUN_AT[min(letters, BEGUN_AT.size) - 1], onlineAt))) {
				onlineAt++
			}
		}
		rows
	}

	/**
	 * The market of Portobello Road is called Portobello Market. So one of the kind that is on the street and has just that for its name, but
	 * for the "road", is what is meant, and not all of the kind near there.
	 */
	private val ofStreet: SearchResult? by lazy {
		val kind = question.kind
		val street = question.where.split(' ')
		if (kind == null || !question.isKindLast || question.isMany || isName || street.size < 2 || !isRoad(street.last())) null
		else {
			val name = NameRanking("${street.dropLast(1).joinToString(" ")} ${question.name.removePrefix(question.where).trim()}")
			spots.firstOrNull { it.objectType == ObjectType.STREET }?.let { spot -> (finds.atSpot + finds.nearest + others).firstOrNull { place ->
				(place.`object` as? Amenity)?.let(kind::accepts) == true && name.isNamed(place) && isNear(place.location, spot.location, SAME_AREA_METRES) } }
		}
	}

	/**
	 * The place of the world that goes by just the name, where nothing does here: Bicester Village is a place to shop before it is the
	 * station for that.
	 */
	private val there: SearchResult? by lazy {
		if (named.isNotEmpty()) null
		else world.filter { typed.isNamed(it) && (fitting.none { place -> place.location != null } || isKnownThere(it)) && !isOutOfTheWay(it) }
			.minWithOrNull(compareBy({ isPast(it) }, { typed.distance(it) }))
	}

	/** "K2": a bus has just that number here, and what else goes by it is far away. */
	private val busHere: SearchResult? by lazy {
		above.map { it.result }.firstOrNull { (it.`object` as? NamedLine)?.line?.name.equals(question.name, ignoreCase = true) }
			?.takeIf { question.where.isEmpty() && finds.online.none { place -> isNear(place.location, around, HERE_METRES) } }
	}

	/** Nothing at all goes by the text: then it may be a guess what is meant by it. */
	private val isNoName: Boolean get() = named.isEmpty() && called.isEmpty() && world.none(typed::isNamed)

	/** The way to Bank leads to the station by that name, and not to the next bank. */
	private val knownEnd: SearchResult? by lazy { if (question.isRoute && question.kind != null && question.where.isEmpty()) best?.takeIf(::isNotable) else null }

	/** Of what is far away that which may be meant: with a postcode in the text only what is there. In Newcastle upon Tyne before any other Newcastle. */
	private val farAway: List<FarResult> by lazy {
		if (question.isAddress && finds.spot != null) farOnes.filter { isNear(it.result.location, finds.spot?.location, AREA_METRES) }
			else farOnes.sortedWith(compareBy({ !it.match.fit.isSure }, { !isInTown(it.result) }))
	}

	/** The town that the text says it is in: the best known by that name. */
	private val farTown: SearchResult? by lazy { spots.firstOrNull()?.takeIf { question.what.isNotEmpty() && isTown(it) } }

	private fun isInTown(place: SearchResult): Boolean = isNear(place.location, farTown?.location, AROUND_METRES)

	/**
	 * The one of these that goes best by the text. Null where several do, each of them somewhere else in the same town and none much farther away, and where the first is only
	 * what the service thinks of first, while others have the name.
	 */
	private val farMeant: SearchResult? get() = farAway.firstOrNull()?.takeIf { it.match.fit.isSure || !isFarSure }?.let { first ->
		val farthest = maxOf(BEYOND_METRES, distanceTo(first.result) * BEYOND_TIMES)
		first.result.takeIf { farAway.none { it.match.isAsGoodAs(first.match) && distanceTo(it.result) <= farthest && (isInTown(it.result) || !isInTown(first.result))
			&& !isNear(it.result.location, first.result.location, SAME_PLACE_METRES) } } }

	/**
	 * What the search key does. [online]: how it stands with the search of a service online for the name. An end of a way is one place: there a house is taken where the
	 * map would have shown all that goes by the text.
	 */
	fun choose(online: Online): Choice {
		val choice = choiceOf(online)
		return (if (isChoosing && choice is Choice.ShowAll && !choice.isToTell) houseOf(choice.results) else null)?.let { Choice.Open(it) } ?: choice
	}

	/**
	 * "48 Doughty Street, London": the house comes first, and no other one that has each of the words is anywhere else. 10 Downing Street is a place of that name,
	 * and there are too many called Tesco. A pub called "The Green" is meant no more than the streets of that name, but the street of a house that is a place is
	 * no other one: 221B Baker Street is a museum, and Baker Street a long one.
	 */
	private fun houseOf(places: List<SearchResult>): SearchResult? {
		val name = NameRanking(question.what.ifEmpty { question.name })
		fun isMeant(place: SearchResult) = (place in finds.atSpot || ranking.answers(place)) && when (place.objectType) {
			ObjectType.HOUSE, ObjectType.STREET -> true
			ObjectType.POI -> name.isNamed(place)
			else -> false
		}
		return places.firstOrNull { it.objectType != ObjectType.SUGGESTION }?.takeIf { first ->
			fun isOfItsKind(place: SearchResult) = place.objectType == first.objectType
				|| first.objectType == ObjectType.POI && (place.objectType != ObjectType.STREET || name.isNamed(place))
			isMeant(first) && places.none { isOfItsKind(it) && isMeant(it) && !isNear(it.location, first.location, SAME_PLACE_METRES) } }
	}

	private fun choiceOf(online: Online): Choice {
		points.firstOrNull()?.let { return Choice.Open(it) }
		// But nobody asks for the way to saffron where a restaurant is called so
		if (question.isRoute && question.kind != null && question.where.isEmpty() && !isChoosing && (question.kind.soldAt.isEmpty() || named.isEmpty())) {
			return Choice.Open(knownEnd ?: words.rowOf(question.kind, question))
		}
		if (isFarMeant && farAway.isNotEmpty() && isUnknown) {
			return farMeant?.let { Choice.Open(it) } ?: Choice.None
		}
		val postcode = finds.online.firstOrNull { (it.`object` as OnlinePlace).isPostcode }
		// The search key takes a text that is almost a kind for it: "cof". A kind farther down is only one that OsmAnd has a word for
		val kind = if (isName) null else whole.firstOrNull { (it.`object` as? OnlinePlace)?.isPostcode != true }?.takeIf { it.`object` is KindSearch }
			?: (kinds.halfSaid(question.name) ?: kinds.mostlySaid(question.name)).takeIf { !isChoosing && question.where.isEmpty() }?.let { words.rowOf(it, question) }
		val lead = lead
		val sight = sight
		val chain = chain
		val offered = above.firstOrNull { it.result.`object` is KindSearch }?.result?.takeIf {
			question.kind != null && question.isMaybeName && !isName && named.isEmpty()
				&& (question.where.isEmpty() || spots.none(NameRanking(question.where)::isNamed)) }
		if (question.isNameFirst && isNoName) {
			// Somebody online may know of it
			val known = typed.onlyMatch(finds.online)
			return when {
				online == Online.OFFERED -> Choice.AskOnline
				known != null -> Choice.Open(known)
				// There are several of that name, all of them in the list
				finds.online.any(typed::fits) -> Choice.None
				else -> Choice.Open(words.rowOf(question.kind!!, question))
			}
		}
		if (question.isAddress && finds.atSpot.isNotEmpty()) {
			return Choice.Open(finds.atSpot[0])
		}
		if (named.isEmpty()) {
			// "Paris, France", "Soho, London"
			if (question.isByComma) {
				(lead ?: sight)?.let { return Choice.Open(it) }
			}
			if (finds.atSpot.isNotEmpty() && !isName) {
				if (finds.spot == null && !question.isAddress && online == Online.OFFERED && NameRanking(question.lines[0]).let { line ->
						finds.atSpot.none { line.fits(it) || line.answers(it) } }) {
					// The 5th Avenue around here is not that of "350 5th Ave, New York, NY 10118"
					return Choice.AskOnline
				}
				// "The Shard, London" is one place, "Tesco in Camden" is several, also if one of them is a "Tesco" and the others have more to it
				if (chain != null) {
					return Choice.ShowAll(chain.title, chain.places, chain.name)
				}
				val what = NameRanking(question.what)
				val place = what.onlyMatch(finds.atSpot) ?: finds.atSpot.filter { what.isNamed(it) && isKnown(it) }.maxByOrNull(::fameOf)
					?: finds.atSpot.singleOrNull { what.isNamed(it) && isWellKnown(it) }
					?: finds.atSpot[0].takeIf { question.lines.size > 1 }
				return if (place != null) Choice.Open(place) else Choice.ShowAll(question.name, finds.atSpot, question.what)
			}
		}
		// Of several of one name the search key takes none, unless the others are far away
		val one = when {
			postcode != null -> postcode
			lead != null -> lead
			sight != null -> sight
			ofStreet != null -> ofStreet
			// "coffee open" is coffee that is open now, and not coffee near the Open University
			offered != null -> offered
			// Of the kind that was meant rather than what has all of its letters somewhere, or was misspelt as well
			kind != null && (named.all(::isFarAbroad) || guessedKind() != null) -> kind
			chain != null -> null
			else -> best ?: nearest.takeIf { ofOneKind == null } ?: onlyCalled() ?: there ?: busHere.takeIf { fitting.isEmpty() && online != Online.NO_CONNECTION }
				?: typed.onlyMatch(finds.online) ?: finds.online.singleOrNull()?.takeIf { fitting.isEmpty() } ?: onlyBegun()
				?: whole.firstOrNull { it.`object` is KindSearch }.takeIf { !isName && named.isEmpty() }
		}
		return when {
			one != null -> Choice.Open(one)
			chain != null -> Choice.ShowAll(chain.title, chain.places, chain.name)
			ofOneKind != null -> Choice.ShowAll(title, inOrder((ofOneKind.orEmpty() + called).distinct()))
			named.any { isNotable(it) && !isAfterRoad(it) } -> Choice.ShowAll(title, named)
			named.any(::isKnown) -> inOrder(named).let { Choice.ShowAll(title, it, isToTell = isManyStreets(it)) }
			// Three shops are called "Tower", and people mean the Tower of London or Tower Bridge
			named.isNotEmpty() -> Choice.ShowAll(title, (whole.filter { it in fitting && isNotable(it) && ranking.leads(it) } + inOrder(named)).distinct())
			called.isNotEmpty() -> Choice.ShowAll(title, called)
			fitting.isNotEmpty() -> Choice.ShowAll(title, (whole.filter { it in fitting } + fitting).distinct().let { all ->
				// With "tate" the two galleries, and not a jeweller called Tateossian
				all.filter { ranking.leads(it) }.takeIf { those -> those.any(::isNotable) } ?: all })
			// "goldenes dachel innsbruk"
			farMeant != null && farAway[0].match.fit == Fit.MISSPELT -> Choice.Open(farAway[0].result)
			online == Online.OFFERED && likely.none { ranking.answers(it) } -> Choice.AskOnline
			farMeant != null && finds.online.isEmpty() -> Choice.Open(farAway[0].result)
			// If the service was asked, the phone had no answer: what it found all the same is not for the map
			!online.isAsked && likely.isNotEmpty() -> Choice.ShowAll(title, likely)
			else -> Choice.None
		}
	}

	/**
	 * With "rough trade" those in the East and in the West are meant as well as the two that have no more to their names: several places
	 * of one kind, and none that people know. One word is the beginning of too many names for that.
	 */
	private val ofOneKind: List<SearchResult>? by lazy {
		val all = if (' ' !in searched || fitting.any { isNotable(it) && ranking.begins(it) }) emptyList()
			else shops.filter { (it in named || ranking.leads(it.localeName.orEmpty())) && !isNamedAfter(it) }
		all.groupBy(::kindOf).values.maxByOrNull { it.size }?.takeIf { same ->
			spotsOf(same) >= LEAST_CHAIN && same.size * 2 > all.size && named.all { it in same } }
	}

	/** It goes by that only in the words of another country, and is far from here: "rest" is how some write Rasht in Iran. */
	private fun isFarAbroad(place: SearchResult): Boolean = ranking.isNamedAbroad(place) && !isNear(place.location, around, HERE_METRES)

	/** "N1 9GU" is a postcode, and not a spot in the Gulf of Guinea. And an article on something without a name is none on a place to go to. */
	private fun isWanted(result: SearchResult): Boolean = !(question.isPostcode && isPoint(result)) && !isNoStreet(result)
		&& !(isOnlyArticle(result) && (result.`object` as Amenity).name.isNullOrEmpty()) && (!isChoosing
		|| result.objectType == ObjectType.SUGGESTION || result.location != null && result.objectType?.hasLocation() == true)

	private fun isPoint(result: SearchResult): Boolean = result.objectType == ObjectType.LOCATION && result.`object` is LatLon

	/** The maps keep houses without a street on one that is called after its village: "<Clapham Junction>". */
	private fun isNoStreet(result: SearchResult): Boolean =
		result.objectType == ObjectType.STREET && result.localeName.orEmpty().startsWith('<')

	/** People know of it from here. Nobody in London means the Hilton Hotel that Dallas once had. */
	private fun isKnownThere(place: SearchResult): Boolean = lengthOf(place) >= TOWN_LENGTH || isNear(place.location, around, HERE_METRES)

	private fun isThe(name: String): Boolean = name.startsWith("the ", ignoreCase = true)

	private fun isThe(result: SearchResult): Boolean = isThe(result.localeName.orEmpty())

	/** What Wikipedia calls a place of the world, without what else leads to its article: "H&M Building" for 4 Times Square. */
	private fun nameOf(place: SearchResult): String = (place.`object` as OnlinePlace).name

	/** It has that name for its own, or is known by it: few have heard that Eastport in Newfoundland was once called Brigton. */
	private fun isKnownAs(name: NameRanking, place: SearchResult): Boolean =
		name.isNamed(place) && (name.isNamed(nameOf(place)) || lengthOf(place) >= TOWN_LENGTH)

	/**
	 * Stretham is a village far from here, and Wikipedia has more to say on Streatham, which it lists for that as well. And Holburn is a hamlet
	 * in the far north that there is little to say on, while everybody here knows Holborn.
	 */
	private fun isOutdone(place: SearchResult, corrected: String): Boolean = NameRanking(corrected).let { name ->
		finds.world.any { isOnPhone(it) && name.isNamed(it) && weightOf(it) > weightOf(place) } || lengthOf(place) < TOWN_LENGTH
			&& finds.known(corrected).any { name.isNamed(it) && isNear(it.location, around, AROUND_METRES) } }

	/** How much Wikipedia has to say on a place of the world, which tells how well known it is. */
	private fun lengthOf(place: SearchResult): Int = (place.`object` as OnlinePlace).articleLength

	/** Of the towns of one name that at hand is meant, if no other is far better known: Lancaster is in Lancashire, but Boston in America. */
	private fun weightOf(place: SearchResult): Double = lengthOf(place) / (1 + distanceTo(place) / FAR_LAND_METRES)

	/** How well known a sight is: by how much it is read about, or, where the map has no number for that, by how much there is to read. */
	private fun weightOf(sight: Sight): Int = maxOf(fameOf(sight.result), if (sight.isTold) LEAST_FAME + sight.length / LETTERS_OF_FAME else 0)

	/** The phone's maps have the part of the world where that is. */
	private fun isOnPhone(place: SearchResult): Boolean = (place.`object` as OnlinePlace).isOnPhone

	private fun sightsFor(name: NameRanking, places: List<SearchResult>, world: List<SearchResult>): List<Sight> {
		val here = world.filter(::isOnPhone)
		// "regent str" is all but the name of Regent Street
		fun isAlmost(sight: SearchResult) = isAlmostTown(name, sight) || name.isLong && name.almostNames(sight) && name.begins(nameOf(sight))
		return here.mapNotNull { sight ->
			val isNamed = name.isNamed(sight)
			// The University of Westminster was once the Regent Street Polytechnic
			val isOther = !isNamed && !name.begins(nameOf(sight)) && here.any { isAlmost(it) && lengthOf(it) >= TOWN_LENGTH }
			if (lengthOf(sight) < (if (isNamed || isAlmost(sight)) TOWN_LENGTH else FAMOUS_LENGTH) || !isNamed && !name.begins(sight) || isOther) null
			else {
				val there = asOnPhone(sight, name, places)
				// Of a part of London the phone has no more than the name, and where it is. "North Greenwich" is one as well, but the station has that name
				val result = if (there != null && isTown(sight) && isTown(there)) at(sight, there.location) else there ?: sight
				Sight(result, isNamed, lengthOf(sight), there?.let { fameOf(it) } ?: 0)
			}
		}.sortedBy { !it.isNamed }
	}

	private fun at(town: SearchResult, spot: LatLon) = SearchResult().apply {
		objectType = town.objectType
		`object` = (town.`object` as OnlinePlace).at(spot)
		localeName = town.localeName
		otherNames = town.otherNames
		location = spot
		preferredZoom = town.preferredZoom
	}

	/**
	 * A sight as the phone has it: by its number, then by its name. Not what is only a part of it: Covent Garden is not the
	 * market in it, and Camden Market no Camden Market Hall. And Trafalgar Square is the square before it is the road around that.
	 * A way for walkers that ends at a station has the number of that.
	 */
	private fun asOnPhone(sight: SearchResult, name: NameRanking, places: List<SearchResult>): SearchResult? {
		val own = NameRanking(nameOf(sight))
		// "Royal Observatory, Greenwich" is the title of the article
		val others = (sight.`object` as OnlinePlace).otherNames.map(::NameRanking)
		// "Camden Locks" is a hairdresser at Camden Lock
		return places.filter { isSame(it, sight) && (numberOf(it) != null || own.distance(it) != 1) && (it.`object` as? Amenity)?.isRouteTrack != true
			&& !isNamedAfter(it) && it.objectType != ObjectType.STREET && (name.isNamed(it) || own.isNamed(it) || !own.leads(it)
			|| numberOf(it) != null && others.any { other -> other.isNamed(it) }) }.minByOrNull {
			(if (numberOf(it) == numberOf(sight)) 0 else 4) + (if (name.isNamed(it) || own.isNamed(it)) 0 else 2) + if (isWellKnown(it)) 0 else 1
		}
	}

	/** Known, but not for much, as the tube station "St. Paul's" is next to the cathedral. */
	private fun isMinor(place: SearchResult): Boolean =
		finds.world.any { isOnPhone(it) && lengthOf(it) < TOWN_LENGTH && isSame(place, it) }

	private fun isWellKnown(result: SearchResult): Boolean = when (val place = result.`object`) {
		is City -> true
		is Amenity -> !place.wikidata.isNullOrEmpty() || isStation(result)
		else -> false
	}

	/** It has its name for itself: who types just that does not mean something more famous that only begins with it. */
	private fun isKnown(place: SearchResult): Boolean = when (place.`object`) {
		is City -> !isBoundary(place)
		is Street -> true
		is Amenity -> isTown(place) || !isMinor(place) && isNotable(place)
		else -> false
	}

	/** People say that they live there. */
	private fun isPartOfTown(place: SearchResult): Boolean = when (val part = place.`object`) {
		is City -> part.type in PARTS
		is Amenity -> isTown(place) && isWellKnown(place)
		else -> false
	}

	/** With "chemis" nobody is on the way to Khemisset in Morocco, which is Chemisset in some language. */
	private fun isFarByOtherName(place: SearchResult): Boolean =
		!isNear(place.location, around, HERE_METRES) && !ranking.fits(place.localeName.orEmpty())

	/** "The Hyde" is a few streets in the north of London, and nobody means those with "hyde". */
	private fun isKnownHere(place: SearchResult): Boolean = isNear(place.location, around, HERE_METRES) && isKnown(place)
		&& !(isThe(place) && !isThe(question.name) && (place.`object` is Street || isSmallPart(place)))

	/** Not so much a place to go to as one to live in, like the few streets that are St Paul's. */
	private fun isSmallPart(place: SearchResult): Boolean = when (val part = place.`object`) {
		is City -> part.type == CityType.NEIGHBOURHOOD
		is Amenity -> part.subType.orEmpty().split(';').any { it == "quarter" || it == "neighbourhood" }
		else -> false
	}

	private fun isStationOf(place: SearchResult, town: SearchResult): Boolean =
		isStation(place) && isNear(place.location, town.location, SAME_AREA_METRES)

	/** The fame of these is that of whom they show. */
	private fun isArt(place: SearchResult): Boolean =
		(place.`object` as? Amenity)?.subType.orEmpty().split(';').any { it == "memorial" || it.startsWith("artwork") }

	/** The number that Wikidata has for a place. */
	private fun numberOf(result: SearchResult): String? = when (val thing = result.`object`) {
		is Amenity -> thing.wikidata
		is OnlinePlace -> thing.tags[Amenity.WIKIDATA]
		else -> null
	}?.ifEmpty { null }

	private fun isNear(a: LatLon?, b: LatLon?, metres: Double): Boolean = a != null && b != null && MapUtils.getDistance(a, b) <= metres

	/**
	 * The phone can have a place as a house and as what is in it, and a place from online may have another name first; a town
	 * has its middle where each of them thinks it is.
	 */
	private fun isSame(a: SearchResult, b: SearchResult): Boolean {
		if ((a.objectType == ObjectType.FAVORITE) != (b.objectType == ObjectType.FAVORITE)) {
			// The café is there as the saved one already
			return isNear(a.location, b.location, SAVED_METRES) && words.titleOf(a).equals(words.titleOf(b), ignoreCase = true)
		}
		val isFirst = a.`object` is OnlinePlace
		val place = (if (isFirst) a else b).`object` as? OnlinePlace
		if (place == null) {
			val metres = when {
				b.objectType == ObjectType.HOUSE -> SAME_PLACE_METRES
				// A hotel as its house and once more as its entrance, and the two stops of a bus
				b.`object` is Amenity && kindOf(a) == kindOf(b) -> SAME_HOUSE_METRES
				else -> return false
			}
			return a.`object` is Amenity && isNear(a.location, b.location, metres) && words.titleOf(a).equals(words.titleOf(b), ignoreCase = true)
		}
		val other = if (isFirst) b else a
		if (numberOf(a) != null && numberOf(b) != null) {
			// The market in Covent Garden is not Covent Garden, though it may be called so
			return numberOf(a) == numberOf(b)
		}
		val isTown = place.isTown && (isTown(other) || other.`object` is OnlinePlace)
		return isNear(a.location, b.location, if (isTown) SAME_TOWN_METRES else SAME_PLACE_METRES)
			&& (listOf(place.name) + place.otherNames).any { NameRanking(it).isNamed(other) }
	}

	/**
	 * The kind of places that a misspelt text was for, once nothing goes by it as a name: "resturants". Nobody means the few
	 * shops that have a "sandwhich" in their names as well, nor Pisa, which is "Piza" in some languages.
	 */
	private fun guessedKind(): PlaceKind? {
		val news = own ?: return null
		correctedKind?.takeIf { finds.tiled.isEmpty() }?.let { return it }
		if (question.kind != null || finds.tiled.isNotEmpty() || isChainCalled) {
			return null
		}
		fun isMeant(place: SearchResult) = isNear(place.location, around, HERE_METRES) || ranking.isCalled(place)
		val isKnownName = news.beginning > 0 && (named.any(::isMeant) || fitting.any { isNotable(it) && isMeant(it) })
		return if (news.finished && !isKnownName) kinds.misspelt(question.name) else null
	}

	/** The same where one or two places are called so, as a restaurant is called "Farmacy": it may be meant all the same. */
	private fun mistypedKind(): PlaceKind? = own?.takeIf {
		question.kind == null && finds.tiled.isEmpty() && it.finished && !it.corrected && named.isNotEmpty() && it.beginning < LEAST_CHAIN && !isChainCalled
	}?.let { kinds.misspelt(question.name) }

	/**
	 * The places that may be meant with where the others are to be. The station and the bus stop are one. A town or a sight of
	 * the world by that name goes first where the phone knows of nothing as well known: "restaurants in Paris". Once one of them
	 * is called just that, no other has it only somewhere in its name, as the Soho Parish School has "Paris".
	 */
	private fun findSpots(): List<SearchResult> {
		val news = finds.spots
		val asked = NameRanking(question.where)
		val name = news?.let { NameRanking(it.searched) } ?: asked
		val candidates = news?.results.orEmpty()
			.filter { it.location != null && it.objectType?.hasLocation() == true && !isNoStreet(it) && name.fits(it) }
		val (close, other) = candidates.partition(::isWellKnown)
		val sights = sightsFor(asked, candidates, finds.worldSpots)
		val far = finds.worldSpots.filter { !isOnPhone(it) && asked.begins(it)
			&& lengthOf(it) >= if (asked.isNamed(it)) TOWN_LENGTH else FAMOUS_LENGTH }
		val (named, begun) = far.sortedByDescending { if (asked.isNamed(it)) weightOf(it) else 0.0 }.partition(asked::isNamed)
		// Cash machines in Soho are not in the café that is called so. And the world has more to say on a town far away than the
		// phone's map of the world: where it is
		val known = close.sortedWith(compareBy({ !name.isNamed(it) }, { question.isInside && !isTown(it) }, { !isNear(it.location, around, HERE_METRES) }))
			.map { place -> named.firstOrNull { isSame(it, place) } ?: place }
		// Nobody looks for restaurants in a pub called the Lancaster
		val isHere = close.any { name.isNamed(it) && isNear(it.location, around, HERE_METRES) && (!question.isInside || isTown(it) || isStation(it)) }
		// And a "gym in camden" is in Camden Town, and in none of the Camdens in America
		val part = if (isHere) null else known.firstOrNull { name.leads(it) && isPartOfTown(it) && isNotable(it) && isNear(it.location, around, AROUND_METRES) }
		val all = sights.filter { it.isNamed }.map { it.result } + listOfNotNull(part) + (if (isHere) known + named else named + known) +
			sights.map { it.result } + begun + other
		val isFound = sights.any { it.isNamed } || named.isNotEmpty() || close.any(name::isNamed)
		fun isCalled(place: SearchResult) = name.isNamed(place) || asked.isNamed(place)
		// Who says "in London" does not mean at the London Palladium, nor is the University of Richmond meant with Richmond
		fun isOther(place: SearchResult, first: SearchResult) = (isTown(place) || isCalled(place) || !question.isInside && !(isTown(first) && isCalled(first)))
			&& isAlsoMeant(place, first)
		val taken = ArrayList<SearchResult>()
		for (place in all) {
			if (taken.size < MOST_SPOTS && (!isFound || (name.begins(place) || asked.begins(place)) && (taken.isEmpty() || isOther(place, taken[0])))
				&& taken.none { isNear(it.location, place.location, SAME_SPOT_METRES) }) {
				taken.add(place)
			}
		}
		return taken
	}

	/** Who looks for restaurants in Soho does not mean SoHo in New York, nor those near the Soho Coffee Company. But there may be more than one Newport. */
	private fun isAlsoMeant(place: SearchResult, first: SearchResult): Boolean = isNear(place.location, first.location, HERE_METRES) && (isNotable(place)
		|| place.`object` is OnlinePlace) || place.`object` is OnlinePlace && first.`object` is OnlinePlace && weightOf(place) * 2 >= weightOf(first)

	private fun chainAtSpot(): Chain? {
		val place = finds.spot ?: return null
		if (question.isAddress || question.lines.size > 1) {
			return null
		}
		val what = NameRanking(question.what)
		// "koko camden" is the one that people know, and no shop for bags
		val isOneKnown = finds.atSpot.count { what.isNamed(it) && isWellKnown(it) } == 1
		val (brand, places) = ofOneBrand(finds.atSpot, what, 2, isAll = true) ?: ofOneName(finds.atSpot, what, 2).takeIf { !isOneKnown } ?: return null
		// All of them there are a Tesco Express
		val name = if (what.leads(brand) && !isThe(brand)) brand.split(' ').take(question.what.split(' ').size).joinToString(" ") else brand
		return Chain(question.what, words.titleAt(name, place, !question.isBeside), places)
	}

	/** Several places of one brand, or of one name and kind where nothing better known goes by it: each pub called The Crown. */
	private fun chainByName(): Chain? {
		// One Everyman has an article, and is a cinema like the others all the same
		val ofName = ofOneName(shops, ranking, LEAST_CHAIN)
		val isKnown = sights.isNotEmpty() || lead != null || town != null || begun.isNotEmpty()
			|| named.any { isKnownHere(it) && ofName?.second?.contains(it) != true }
		// "odeon cinema" is each Odeon, also those that have the name of a square after it
		brandCalled?.takeIf { !isKnown }?.let { return Chain(it.name, it.name, inOrder(it.places)) }
		// Victoria is not Victoria's Secret. And with a dozen pubs called The Crown "the crown" is not on its way to a Crowne Plaza
		val (name, same) = brand?.takeIf { isBrand || !isKnown && it.places.size >= (ofName?.second?.size ?: 0) }?.let { it.name to it.places }
			?: ofName?.takeIf { !isKnown } ?: return null
		// "Costa Coffee" has just "Costa" over most of its doors, and those are cafés too
		return Chain(name, name, inOrder((same + called).distinct()))
	}

	/** The nearest of a chain first, and its cash machines and docking stations after the bank. */
	private fun inOrder(places: List<SearchResult>): List<SearchResult> = places.sortedWith(compareBy({ isNamedAfter(it) }, { distanceTo(it) }))

	/**
	 * The brand that so many of the places have, and those of it: "Tesco Express" and "Tesco Extra" are both Tesco. [isAll]: also where none
	 * of them is on the map with just that for its brand.
	 */
	private fun ofOneBrand(places: List<SearchResult>, asked: NameRanking, least: Int, isAll: Boolean = false): Pair<String, List<SearchResult>>? {
		val brands = places.mapNotNull { (it.`object` as? Amenity)?.getAdditionalInfo(Amenity.BRAND)?.trim()?.ifEmpty { null } }
			.groupingBy { it }.eachCount().filter { asked.fits(it.key) }
		if (brands.values.sum() < least) {
			return null
		}
		// Of the British Heart Foundation and the British Red Cross neither is called "British". But one Tesco among many a Tesco Express is enough
		val name = brands.keys.map { it.split(' ') }.reduce { a, b -> a.zip(b).takeWhile { it.first == it.second }.map { it.first } }
			.joinToString(" ").takeIf { (isAll || it in brands) && asked.fits(it) }
			?: brands.maxBy { it.value }.takeIf { it.value >= least }?.key ?: return null
		val brand = NameRanking(name)
		val own = places.filter { brand.fits((it.`object` as? Amenity)?.getAdditionalInfo(Amenity.BRAND).orEmpty()) }
		// The map does not have the brand of each Costa. But Westfield Park is no place to shop
		val kinds = own.mapTo(HashSet(), ::kindOf)
		return asOnDoors(name, own) to places.filter { it in own || brand.begins(it) && kindOf(it) in kinds }
	}

	/** The brand is "currys" on the map, and over most of its doors stands "Currys". */
	private fun asOnDoors(brand: String, places: List<SearchResult>): String = places.map { it.localeName.orEmpty() }
		.filter { it.equals(brand, ignoreCase = true) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: brand

	/** The first of its types. */
	private fun kindOf(place: SearchResult): String = (place.`object` as? Amenity)?.subType.orEmpty().substringBefore(';')

	/** A kind of places by OsmAnd's word for it, or all that is of a brand. */
	private fun isTypeRow(row: SearchResult): Boolean = row.objectType == ObjectType.POI_TYPE && row.`object` !is KindSearch

	/**
	 * The same for places of one kind that are called just that, in so many spots: the Shard can be on the map as a building and
	 * as a sight, and Heathrow as a weather station and as a junction of a motorway.
	 */
	private fun ofOneName(places: List<SearchResult>, asked: NameRanking, least: Int): Pair<String, List<SearchResult>>? {
		val same = places.filter { it.`object` is Amenity && asked.isNamed(it) && !isNamedAfter(it) }
			.groupBy { (it.`object` as Amenity).run { name.orEmpty().trim().lowercase() to subType.orEmpty().substringBefore(';') } }
			.values.maxByOrNull { it.size } ?: return null
		return if (spotsOf(same) < least) null else (same[0].`object` as Amenity).name.trim() to places.filter { asked.isNamed(it) }
	}

	/** In how many places these are. */
	private fun spotsOf(places: List<SearchResult>): Int {
		val spots = ArrayList<SearchResult>()
		places.forEach { place -> if (spots.none { isNear(it.location, place.location, SAME_PLACE_METRES) }) spots.add(place) }
		return spots.size
	}

	/**
	 * Of several of one name the one that is known far better than the others: Rome in Italy, and Liberty in London, not in
	 * Missouri. If none is, "Victoria" is a station before it is a pub, and "Camden Town" a part of London before it is a
	 * station. A town far away is only meant where nothing around here that has its name is known: not Kingston in Jamaica.
	 */
	private fun mainOf(places: List<SearchResult>): SearchResult? {
		val here = places.filter { isNear(it.location, around, HERE_METRES) }
		val near = if (here.any(::isNotable)) here else places
		// Paris is what most is read about by that name, and no hairdresser
		if (near !== here) {
			known.firstOrNull { it in places && isTown(it) }?.let { return it }
		}
		// Not what has that for another of its names, if something else is known by it, nor the City Hall that is none any more
		val called = near.filter { ranking.isCalled(it) }.takeIf { it.any(::isNotable) } ?: near
		val all = called.filterNot(::isOnlyArticle).takeIf { those -> those.any { fameOf(it) >= KNOWN_FAME } } ?: called
		val best = all.maxByOrNull(::fameOf) ?: return null
		if (fameOf(best) >= (if (here.isEmpty()) LEAST_FAME else KNOWN_FAME)
			&& all.all { fameOf(best) - fameOf(it) >= AHEAD || isNear(it.location, best.location, SAME_AREA_METRES) }
			// Whitehall is the street at hand, and not the museum by that name out in Cheam
			&& (fameOf(best) >= SIGHT_FAME || all.none { isKnown(it) && isFar(best, distanceTo(it)) })) {
			return all.firstOrNull { isStation(best) && isTown(it) && isNear(it.location, best.location, SAME_AREA_METRES) } ?: best
		}
		val main = here.ifEmpty { places }.filter { it in all && (isTown(it) || isStation(it) || isAirport(it)) }
		// Seven Sisters is a station before it is a ward of that name
		val first = main.firstOrNull { isTown(it) && !isBoundary(it) } ?: main.firstOrNull { !isTown(it) } ?: main.firstOrNull() ?: return null
		return first.takeIf { main.all { isNear(it.location, first.location, SAME_AREA_METRES) } } ?: nearestOf(main)
	}

	/**
	 * Of several of one name the one that is around here, if the next one is far away: of the cafés "Bar Italia" that in Soho. The
	 * stops of a bus do not count where something else has the name.
	 */
	private fun nearestOf(places: List<SearchResult>): SearchResult? {
		val all = places.filterNot(::isNamedAfter).ifEmpty { places }
		val nearest = all.minByOrNull(::distanceTo) ?: return null
		val metres = distanceTo(nearest)
		val (here, others) = all.partition { isNear(it.location, nearest.location, SAME_PLACE_METRES) || isSameStreet(it, nearest) }
		// The Broadway Market that has an article is nearer than the one that has none. But Monmouth Coffee has four cafés
		val isOneKnown = isWellKnown(nearest) && others.none(::isWellKnown) && spotsOf(all) < LEAST_CHAIN
		return if (!isOneKnown && others.any { !isFar(it, metres) }) null
			else here.firstOrNull(::isWellKnown) ?: here.firstOrNull { it.objectType != ObjectType.STREET } ?: nearest
	}

	private fun distanceTo(place: SearchResult): Double = MapUtils.getDistance(place.location, around)

	/** Nobody means that one, with another of its name so many [metres] away. */
	private fun isFar(place: SearchResult, metres: Double): Boolean = distanceTo(place) > maxOf(FAR_METRES, metres * FAR_TIMES)

	/**
	 * Each town has a High Street, and which of them is meant nobody can know. But the one other Columbia Road is far out, and people mean
	 * that with the flower market. [streets]: the nearest first.
	 */
	private fun isManyStreets(streets: List<SearchResult>): Boolean {
		val first = streets[0].takeIf { it.objectType == ObjectType.STREET } ?: return false
		val metres = distanceTo(first)
		val others = streets.filter { it.objectType == ObjectType.STREET && !isSameStreet(it, first) && !isFar(it, metres) }
		return others.size > FEW_STREETS || others.any { distanceTo(it) < metres * 2 }
	}

	/** A long street is there once for each part of the town that it runs through. */
	private fun isSameStreet(a: SearchResult, b: SearchResult): Boolean = a.objectType == ObjectType.STREET && b.objectType == ObjectType.STREET
		&& streetKey(words.titleOf(a)) == streetKey(words.titleOf(b)) && isNear(a.location, b.location, SAME_AREA_METRES)

	/**
	 * With "paddin" and the search key it is what the list begins with, if people know that and nothing goes by just those letters. And
	 * the one place around here that such letters can be meant for: Selfridges with "selfr", and one Westfield is that in Stratford.
	 */
	private fun onlyBegun(): SearchResult? {
		val first = whole.firstOrNull { it.objectType != ObjectType.SUGGESTION }
		if (first == null || named.isNotEmpty() || called.isNotEmpty()) {
			return null
		}
		if (first in begun || isNotable(first) && ranking.begins(first) && !ranking.leads(first)) {
			return first
		}
		// "heathrow express" is where its tickets are sold, and not each Holiday Inn Express at Heathrow
		if (' ' in searched && ranking.leads(first) && fitting.all { !ranking.leads(it) || isNear(it.location, first.location, SAME_SPOT_METRES) }) {
			return first
		}
		val all = fitting.filter { (ranking.almostNames(it) || isNotable(it) && ranking.begins(it) && !isAside(it))
			&& isNear(it.location, around, AROUND_METRES) }
		// A "high commission" is there for each of a dozen countries
		val isOneOfMany = fitting.count { ranking.leads(it) && kindOf(it) == kindOf(first) && !isNear(it.location, first.location, SAME_SPOT_METRES) } > 1
		return first.takeIf { !isOneOfMany && it in all && all.all { place -> isNear(place.location, it.location, SAME_SPOT_METRES) } }
	}

	/** The place that is of the name and the kind, or the first of those around one spot. */
	private fun onlyCalled(): SearchResult? {
		// "the mayflower pub" is one, and not a takeaway by that name. The map may have another word for each: a Greggs is no bakery there
		val called = called.filter { (it.`object` as? Amenity)?.let { place -> question.calledKind?.accepts(place) } == true }.ifEmpty { called }
		val first = called.firstOrNull() ?: return null
		// The four cafés of the Monmouth Coffee Company, rather than the bakery called Monmouth
		val same = called.filter(ranking::begins).ifEmpty { called.filter(NameRanking(calledName)::isNamed) }.ifEmpty { called }
		return first.takeIf { same.all { isNear(it.location, first.location, SAME_SPOT_METRES) } } ?: nearestOf(same)
	}

	/** The rows of the list, each place and each kind of places once. */
	private inner class Rows {
		/** Those that the list shows, and with them those that have a row above it. */
		val all = ArrayList<SearchResult>()
		val whole = ArrayList<SearchResult>()
		private val things = HashSet<Any>()
		/** From which of its lists a saved place is there. */
		private val lists = HashMap<Any, String?>()
		/** By title, where the parts of a street are that a row stands for. */
		private val streets = HashMap<String, ArrayList<LatLon>>()

		fun add(result: SearchResult) {
			val kind = (result.`object` as? AbstractPoiType)?.takeIf { result.objectType == ObjectType.POI_TYPE }?.let { kinds.of(it.keyName) }
			if (kind != null && result.spatialResult?.referenceObject != null) {
				// "Café" near Flores, for "cafe de flore": where a kind of ours is meant to be near to something, we have found that
				return
			}
			val row = kind?.let { words.rowOf(it, question) } ?: result
			val thing = (row.`object` as? KindSearch)?.title ?: row.`object` ?: row
			// To OsmAnd a saved place is another thing for each list that it is in
			val isFromOtherList = words.savedKeyOf(row)?.let { lists.getOrPut(it) { words.savedListOf(row) } != words.savedListOf(row) } == true
			val isAbove = isAbove(row)
			if (thing in things || isFromOtherList || isAbove && row.`object` is KindSearch || isCovered(row) || isPartOfStreet(row) || isPartOfTown(row) || isLine && isPartOfLine(row)) {
				return
			}
			things.add(thing)
			val same = whole.firstOrNull { isSame(it, row) }
			if (same == null) {
				whole.add(row)
				if (!isAbove) {
					all.add(row)
				}
			} else if (isFromWikipedia(same) && row.`object` is OnlinePlace && !isFromWikipedia(row)
				// OpenStreetMap knows the address and the hours of a place, Wikipedia only what it is. And of two on the phone one has an article
				|| same.`object` is Amenity && row.`object` is Amenity && !isWellKnown(same) && isWellKnown(row)) {
				listOf(whole, all).forEach { rows -> rows.replaceAll { if (it === same) row else it } }
			}
		}

		/**
		 * A long street is there once for each part of the town that it runs through, and people look for one Oxford Street. The same
		 * goes for the road around Soho Square, once the square has a row.
		 */
		private fun isPartOfStreet(row: SearchResult): Boolean {
			val at = row.location ?: return false
			val parts = streets.getOrPut(streetKey(row.localeName.orEmpty().substringBefore(" ("))) { ArrayList() }
			val isPart = row.objectType == ObjectType.STREET && parts.any { isNear(it, at, SAME_AREA_METRES) }
			// Baker Street is a station and a street, and Old Street as well
			if (row.objectType == ObjectType.STREET || row.`object` is OnlinePlace || isOnlyArticle(row) || typesOf(row).any { it in ROAD_PLACES }) {
				parts.add(at)
			}
			return isPart
		}

		/** The ward or the old borough that has the name of a part of town, and an article: "Shoreditch" is in the list by then. */
		private fun isPartOfTown(row: SearchResult): Boolean = isOnlyArticle(row) && whole.any { isTown(it)
			&& isNear(it.location, row.location, AREA_METRES) && words.titleOf(it).equals(words.titleOf(row), ignoreCase = true) }

		private fun isFromWikipedia(row: SearchResult): Boolean = (row.`object` as? OnlinePlace)?.isFromWikipedia == true

		/** Puts the row for a kind of places among the others. False if it is there. */
		fun insert(row: SearchResult, at: Int): Boolean {
			if (!things.add((row.`object` as KindSearch).title)) {
				return false
			}
			listOf(all, whole).forEach { it.add(min(at, it.size), row) }
			return true
		}

		private fun isAbove(row: SearchResult): Boolean {
			val kind = row.`object` as? KindSearch
			val saved = words.savedKeyOf(row)
			return above.any { other ->
				when {
					kind != null -> (other.result.`object` as? KindSearch)?.title == kind.title
					other.number != null && other.number == numberOf(row) -> true
					// "Caffè Nero 2" of one list is "Caffè Nero" in another. What was looked for before has only the name and the spot
					saved != null && words.savedListOf(other.result) != words.savedListOf(row) && (saved == words.savedKeyOf(other.result)
						|| isNear(other.result.location, row.location, VERY_SPOT_METRES)
						&& other.title.replace(NUMBER_BEHIND, "").equals(words.titleOf(row).replace(NUMBER_BEHIND, ""), ignoreCase = true)) -> true
					else -> isNear(other.result.location, row.location, SAME_PLACE_METRES) && other.title.equals(words.titleOf(row), ignoreCase = true)
				}
			}
		}

		/** A kind of OsmAnd's or a brand, where a row of ours stands for as much: "Coffee shop", or "Tesco Extra" as a brand. */
		private fun isCovered(row: SearchResult): Boolean = row.objectType == ObjectType.POI_TYPE && row.`object` !is KindSearch
			&& (question.kind != null || chain != null || above.any { it.result.`object` is KindSearch })
	}

	private companion object {
		/** Two letters are the beginning of anything. */
		const val LEAST_SPOT = 3
		/** Where the row for a kind stands that has one letter, two, or more. */
		val BEGUN_AT = intArrayOf(5, 2, 1)
		/** The length of Wikipedia's article on a place that goes before those nearby: by its full name, by its beginning. */
		const val TOWN_LENGTH = 20_000
		const val FAMOUS_LENGTH = 60_000
		/** The same for one that has the name of a known place around here: by how far away it is as well. */
		const val LEAST_WEIGHT = 10_000.0
		/** How well known a place of the phone is for everybody to know it. */
		const val SIGHT_FAME = 2000
		/** And to go before others though only some word of its name was typed. */
		const val GREAT_FAME = 2400
		/** How much better known than others of its name a place has to be, and than others that begin with what was typed. */
		const val AHEAD = 200
		/** So much of an article is worth one of the points for how much it is read. */
		const val LETTERS_OF_FAME = 100
		/** What each place down Wikipedia's list takes from a town of one name with others. */
		const val LESS_BY_PLACE = 0.2
		/** So many times longer is the article on a station that is meant before the part of town. */
		const val FAR_LONGER = 3
		const val WELL_AHEAD = 700
		const val FAR_AHEAD = 900
		/** Farther away than this, nothing is around here, and this is as far as a town and its suburbs go. */
		const val HERE_METRES = 100_000.0
		const val AROUND_METRES = 40_000.0
		const val AT_HAND_METRES = 2000.0
		/** Nearer than this, a place of just that name is meant before one of the world that begins with it. */
		const val CLOSE_METRES = 5000.0
		/** A place from online this near a place of the same name on the phone is that place. */
		const val SAME_PLACE_METRES = 300.0
		const val SAME_HOUSE_METRES = 100.0
		/** The next one of a chain is farther away. */
		const val SAVED_METRES = 60.0
		const val VERY_SPOT_METRES = 1.0
		/** What OsmAnd puts behind the name of a saved place if its list has that already. */
		val NUMBER_BEHIND = Regex("( \\d+)+$")
		const val SAME_TOWN_METRES = 8000.0
		const val SAME_SPOT_METRES = 1000.0
		/** A part of a town and its station, and all that is named after that part. */
		const val SAME_AREA_METRES = 1500.0
		const val AREA_METRES = 2500.0
		const val FAR_LAND_METRES = 1_000_000.0
		/** The second place of a name is not meant from here on, and this many times farther than the first. */
		const val FAR_METRES = 3000.0
		const val FAR_TIMES = 5
		/** The same for two places that are both far away. */
		const val BEYOND_METRES = 100_000.0
		const val BEYOND_TIMES = 3
		/** With so many letters wrong a text is not the name of a street here, but that of one somewhere else. */
		const val MOST_SLIPS = 2
		const val MOST_CALLED = 2
		const val FEW_STREETS = 3
		const val MOST_SPOTS = 4
		const val MOST_AT_ADDRESS = 5
		const val MOST_BY_NAME = 60
		const val MOST_FAMOUS = 4
		const val MOST_KNOWN = 3
		const val MOST_EARLY = 2
		const val MOST_EARLY_LETTERS = 5
		const val MOST_OF_WORLD = 3
		const val MOST_STOPS = 10
		const val MOST_AS_TYPED = 10
		const val MOST_OTHERS = 5
		const val LEAST_CHAIN = 3
		const val MANY = 10
		val ROADS = setOf("street", "st", "road", "rd", "lane", "ln", "avenue", "ave", "crescent", "terrace", "drive", "close", "mews", "row")
		/** Of these there are several in each part of a town, though one may have an article: "dalston nightclub" is any of them. */
		val COMMON = listOf("nightclub", "music_venue", "playground", "hostel")
		/** What a road around it, along it or over it has its name from, and people go to rather than to that. */
		val ROAD_PLACES = STREET_PLACES + "bridge"
		val PARTS = setOf(CityType.CITY, CityType.TOWN, CityType.SUBURB, CityType.BOROUGH, CityType.DISTRICT)
	}
}
