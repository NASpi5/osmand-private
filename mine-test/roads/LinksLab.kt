package net.osmand.plus.mine.place

import net.osmand.data.LatLon
import net.osmand.plus.mine.directions.WayToShare
import net.osmand.plus.mine.search.Travel
import net.osmand.util.GeoPointParserUtil
import kotlin.math.abs
import kotlin.system.exitProcess

/** What a link of another app asks for: a way, a search or a place. */
private class LinksLab {

	private var right = 0
	private var wrong = 0

	private fun check(what: String, isRight: Boolean, found: Any?) {
		if (isRight) right++ else wrong++
		println("${if (isRight) "right" else "WRONG"} $what: $found")
	}

	private fun isAt(found: LatLon?, wanted: LatLon?): Boolean =
		if (found == null || wanted == null) found == wanted else abs(found.latitude - wanted.latitude) < 1e-6 && abs(found.longitude - wanted.longitude) < 1e-6

	private fun say(end: LinkedEnd?): String = if (end == null) "here" else listOfNotNull(end.words, end.at?.let { "${it.latitude}, ${it.longitude}" }).joinToString(" at ")

	/** [from] and [to]: a spot, words, or both. */
	private fun way(link: String, to: End, from: End? = null, by: Travel? = null, stops: List<LatLon> = emptyList()) {
		val way = WayLink.of(link)
		fun isAs(end: LinkedEnd?, wanted: End?) = if (end == null || wanted == null) (end == null) == (wanted == null) else end.words == wanted.words && isAt(end.at, wanted.at)
		check(link, way != null && isAs(way.to, to) && isAs(way.from, from) && way.by == by && way.stops.size == stops.size && way.stops.zip(stops).all { (stop, at) -> isAt(stop.at, at) },
			way?.let { "${say(it.from)} to ${say(it.to)}, by ${it.by}, over ${it.stops.map(::say)}" })
	}

	private class End(val at: LatLon? = null, val words: String? = null)

	private fun search(link: String, words: String?, at: LatLon? = null) {
		val search = SearchLink.of(link)
		check(link, search != null && search.words == words && isAt(search.at, at) && WayLink.of(link) == null, search?.let { "${it.words} at ${it.at}" })
	}

	/** Neither of them: OsmAnd's parser has it. */
	private fun other(link: String) = check("$link is no way and no search", WayLink.of(link) == null && SearchLink.of(link) == null, SearchLink.of(link)?.words)

	private fun spot(text: String, at: LatLon?) = check("\"$text\"", isAt(spotOf(text), at), spotOf(text))

	/** What the parser makes of it. */
	private fun place(link: String, at: LatLon?, query: String? = null) {
		val point = GeoPointParserUtil.parsePoints(link)?.firstOrNull()
		check("$link by the parser", if (query != null) point?.query == query else point != null && point.isGeoPoint
			&& isAt(LatLon(point.latitude, point.longitude), at ?: LatLon(0.0, 0.0)), point)
	}

	/** A text of another app can be anything, and is read before the map is there. */
	private fun quick(what: String, link: String) {
		val began = System.nanoTime()
		val way = WayLink.of(link)
		val search = SearchLink.of(link)
		val millis = (System.nanoTime() - began) / 1_000_000
		check("$what is read at once", millis < 1500, "$millis ms, ${if (way != null) "a way" else if (search != null) "a search" else "neither"}")
	}

	fun run() {
		val square = LatLon(51.508, -0.1281)
		val museum = LatLon(51.5194, -0.127)
		val tower = LatLon(51.5081124, -0.0759493)
		way("https://www.google.com/maps/dir/?api=1&destination=51.5194,-0.1270", End(museum))
		way("https://www.google.com/maps/dir/?api=1&origin=51.5080%2C-0.1281&destination=1+Strand%2C+London&travelmode=walking", End(words = "1 Strand, London"), End(square), Travel.WALK)
		way("https://www.google.com/maps/dir/?api=1&destination=British+Museum&waypoints=51.5080,-0.1281%7CCovent+Garden%7C51.5194,-0.1270", End(words = "British Museum"),
			stops = listOf(square, museum))
		way("https://www.google.com/maps/dir//51.5194,-0.1270/@51.51,-0.12,14z/data=!3m1!4b1!4m2!4m1!3e2", End(museum), by = Travel.WALK)
		way("https://www.google.co.uk/maps/dir/British+Museum/Tower+of+London/@51.51,-0.1,14z/data=!4m14!4m13!1m5!1m1!1s0x1:0x2!2m2!1d-0.127!2d51.5194!1m5!1m1!1s0x3:0x4!2m2!1d-0.0759493!2d51.5081124!3e3",
			End(tower, "Tower of London"), End(museum, "British Museum"), Travel.TRANSIT)
		way("https://www.google.com/maps/dir/51.508,-0.1281/Tower+of+London/@51.51,-0.1,14z/data=!4m9!4m8!1m0!1m5!1m1!1s0x3:0x4!2m2!1d-0.0759493!2d51.5081124!3e0", End(tower, "Tower of London"), End(square),
			Travel.DRIVE)
		way("https://www.google.com/maps/dir/British+Museum/Covent+Garden/Tower+of+London", End(words = "Tower of London"), End(words = "British Museum"))
		way("https://maps.google.com/maps?saddr=My+Location&daddr=48+Doughty+Street,+London&dirflg=w", End(words = "48 Doughty Street, London"), by = Travel.WALK)
		way("https://maps.google.co.uk/maps?saddr=51.508,-0.1281&daddr=51.5081124,-0.0759493+to:51.5194,-0.127", End(museum), End(square), stops = listOf(tower))
		way("http://maps.google.com/?daddr=51.5080,-0.1281+(Trafalgar+Square)", End(square, "Trafalgar Square"))
		way("https://www.openstreetmap.org/directions?engine=fossgis_osrm_foot&route=51.5080,-0.1281;51.5194,-0.1270", End(museum), End(square), Travel.WALK)
		way("https://www.openstreetmap.org/directions?engine=graphhopper_bicycle&route=51.5080%2C-0.1281%3B51.5081124%2C-0.0759493%3B51.5194%2C-0.1270#map=14/51.5100/-0.1200", End(museum), End(square),
			Travel.CYCLE, listOf(tower))
		way("https://www.openstreetmap.org/directions?from=51.5080%2C-0.1281&to=British%20Museum#map=15/51.51/-0.12", End(words = "British Museum"), End(square))
		way("https://maps.apple.com/?daddr=1+Strand,+London&dirflg=r", End(words = "1 Strand, London"), by = Travel.TRANSIT)
		way("https://maps.apple.com/directions?source=51.508,-0.1281&destination=51.5194,-0.127&mode=driving", End(museum), End(square), Travel.DRIVE)
		way("https://maps.apple.com/directions?source=51.508,-0.1281&waypoint=51.5081124,-0.0759493&waypoint=Covent+Garden&destination=British+Museum&mode=cycling", End(words = "British Museum"), End(square),
			Travel.CYCLE, listOf(tower))
		way("google.navigation:q=48+Doughty+Street,+London", End(words = "48 Doughty Street, London"))
		way("google.navigation:q=51.5194,-0.1270&mode=b", End(museum), by = Travel.CYCLE)
		way("google.navigation:///?ll=51.5194,-0.1270&mode=w", End(museum), by = Travel.WALK)
		way("google.navigation:q=100%+Juice", End(words = "100% Juice"))
		way("google.navigation:q=Marks+%26+Spencer&mode=d", End(words = "Marks & Spencer"), by = Travel.DRIVE)
		way("google.navigation:q=Marks & Spencer&mode=d", End(words = "Marks & Spencer"), by = Travel.DRIVE)

		// What we write ourselves is read again as it was: for somebody else, and for an icon on the home screen
		val gate = LatLon(51.50811, -0.07595)
		val corner = LatLon(51.5, -0.1)
		val trip = WayToShare(WayToShare.Point(square, "Trafalgar Square"), WayToShare.Point(museum, "British Museum (Main Entrance), Great Russell St"),
			listOf(WayToShare.Point(gate, "Tea & Cake | Tower"), WayToShare.Point(corner, "")), Travel.CYCLE)
		way(trip.link, End(museum), End(square), Travel.CYCLE, listOf(gate, corner))
		way(trip.own("bicycle", goes = false), End(museum, "British Museum (Main Entrance), Great Russell St"), End(square, "Trafalgar Square"), stops = listOf(gate, corner))
		val icon = WayLink.of(trip.own("bicycle", goes = false))
		check("a trip on the home screen keeps its names and its profile", icon != null && icon.profile == "bicycle" && !icon.goes && icon.to.name == "British Museum (Main Entrance), Great Russell St"
			&& icon.stops.map { it.name } == listOf("Tea & Cake / Tower", null), icon?.stops?.map { it.name })
		val simple = WayToShare(null, WayToShare.Point(museum, "British Museum"), emptyList(), Travel.DRIVE)
		way(simple.link, End(museum), by = Travel.DRIVE)
		check("a link for others does not tell where the phone is", simple.link == "https://www.openstreetmap.org/directions?engine=fossgis_osrm_car&route=;51.51940,-0.12700", simple.link)
		check("one from the phone's place begins at once", WayLink.of(simple.own("car", goes = true))?.run { goes && from == null && profile == "car" } == true, simple.own("car", goes = true))
		check("a link of another app begins nothing", WayLink.of("google.navigation:q=51.5194,-0.1270&mode=d")?.run { !goes && profile == null } == true, null)

		search("https://www.google.com/maps/search/?api=1&query=British+Museum", "British Museum")
		search("https://www.google.com/maps/search/?api=1&query=British+Museum&query_place_id=ChIJB9OTMDIbdkgRp0JWbW8Zsf8", "British Museum")
		search("https://www.google.com/maps/search/?api=1&query=51.5194%2C-0.1270", null, museum)
		search("https://www.google.com/maps/search/pharmacy/@51.5194,-0.127,15z", "pharmacy", museum)
		search("https://www.google.com/maps/search/fish+%26+chips/@51.5194,-0.127,15z/data=!3m1!4b1", "fish & chips", museum)
		search("https://www.google.com/maps/@?api=1&map_action=map&center=51.5080%2C-0.1281&zoom=12&basemap=terrain", null, square)
		search("https://www.openstreetmap.org/search?query=Covent%20Garden#map=16/51.5194/-0.1270", "Covent Garden", museum)
		search("https://www.openstreetmap.org/search?query=Covent%20Garden", "Covent Garden")

		search("https://maps.apple.com/search?query=pizza&center=51.5194,-0.127&span=0.02,0.02", "pizza", museum)
		search("https://maps.apple.com/?q=fish+%26+chips&sll=51.5194,-0.127&z=14", "fish & chips", museum)
		search("https://maps.apple.com/?address=1+Strand,+London", "1 Strand, London")
		search("https://maps.apple.com/frame?center=51.5194,-0.127&span=0.02,0.02", null, museum)

		quick("a link with many blanks", "https://maps.google.com/?daddr=1+Strand" + "+".repeat(40_000) + "x")
		quick("a link with many brackets", "google.navigation:q=" + "(".repeat(40_000))
		quick("a link with many numbers", "https://www.google.com/maps/dir/a/b/data=" + "!2m2!1d1".repeat(5_000))
		quick("a link with many parts", "https://www.google.com/maps/dir/?api=1&" + "destination&".repeat(5_000))

		other("https://maps.apple.com/place?coordinate=51.5194,-0.127&name=British+Museum")
		other("https://maps.apple.com/?ll=51.5194,-0.127&q=British+Museum")
		other("https://www.google.com/maps/place/British+Museum/@51.5194,-0.127,17z")
		other("https://www.google.com/maps/dir/?api=1&destination=place_id:ChIJB9OTMDIbdkgRp0JWbW8Zsf8")
		other("https://www.google.com/search?q=directions+to+the+british+museum")
		other("https://maps.google.com/?q=51.5080,-0.1281(Trafalgar+Square)")
		other("https://www.openstreetmap.org/#map=15/51.5080/-0.1281")
		other("https://www.example.org/maps/dir/British+Museum/Tower+of+London")
		other("geo:51.5080,-0.1281")
		other("geo:0,0?q=1+Strand")

		spot("51.5080, -0.1281", square)
		spot("51.5080,-0.1281,35", square)
		spot("loc:51.5080,-0.1281", square)
		spot("+51.5080,-0.1281", square)
		spot("51,5080,-0,1281", square)
		spot("51, 5", LatLon(51.0, 5.0))
		spot("51,5,20", LatLon(51.0, 5.0))
		spot("0,0", null)
		spot("51.5,520008", null)
		spot("1 Strand, London", null)
		spot("51.5080", null)

		place("geo:51.5080,-0.1281", square)
		place("geo:51.5080,-0.1281,35?z=15", square)
		place("geo:51,5080,-0,1281", square)
		place("geo:51,5080,-0,1281?z=12", square)
		place("geo:51,520008", null)
		place("geo:0,0?q=51.5080,-0.1281(Trafalgar%20Square)", square)
		place("geo:0,0?q=1+Strand", null, "1 Strand")
		place("https://www.google.com/maps/place/British+Museum/@51.5194,-0.127,17z", museum)

		println("$right right, $wrong wrong")
		if (wrong > 0) {
			exitProcess(1)
		}
	}
}

fun main() = LinksLab().run()
