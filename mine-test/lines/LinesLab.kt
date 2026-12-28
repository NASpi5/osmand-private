package net.osmand.plus.mine.engine

import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.TransportRoute
import net.osmand.data.TransportStop
import net.osmand.router.TransportStopsRouteReader
import net.osmand.util.MapUtils
import java.io.File
import java.io.RandomAccessFile

private val ON_RAILS = setOf("subway", "light_rail", "tram", "train", "monorail", "funicular")

private val TUBE = listOf("bakerloo", "central", "circle", "district", "hammersmith & city", "jubilee", "metropolitan", "northern",
	"piccadilly", "victoria", "waterloo & city")
private val RAIL = listOf("elizabeth", "liberty", "lioness", "mildmay", "suffragette", "weaver", "windrush")

/**
 * The lines lab: the routes on rails of OsmAnd's maps in a folder, as the map engine reads them (EngineTransit), laid out by the
 * app's own LineLayout.
 *
 * rails.txt has a route a line: kind, number, name, colour, and its ways, each as latitudes and longitudes in 0.00001 degrees.
 * laid.txt has a chain of tracks a line, as the map draws it: its lines, and where it runs, in degrees.
 */
fun main(args: Array<String>) {
	val files = File(args[0]).listFiles { file -> file.name.endsWith(".obf") }.orEmpty().sorted()
		.map { BinaryMapIndexReader(RandomAccessFile(it, "r"), it) }
	val request = BinaryMapIndexReader.buildSearchTransportRequest(MapUtils.get31TileNumberX(-0.60), MapUtils.get31TileNumberX(0.40),
		MapUtils.get31TileNumberY(51.75), MapUtils.get31TileNumberY(51.22), -1, ArrayList<TransportStop>())
	val stops = TransportStopsRouteReader(files).readMergedTransportStops(request)
	val routes = LinkedHashMap<Long, TransportRoute>()
	for (stop in stops) {
		for (route in stop.routes.orEmpty()) {
			if (route != null && route.type in ON_RAILS) {
				routes.putIfAbsent(route.id, route)
			}
		}
	}
	File(args[1], "rails.txt").bufferedWriter().use { writer ->
		for (route in routes.values) {
			writer.append(listOf(route.type, route.ref, route.name, route.color).joinToString("\t") { it.orEmpty().replace(Regex("\\s+"), " ") })
			for (way in route.forwardWays) {
				writer.append('\t')
				way?.nodes.orEmpty().forEachIndexed { i, node ->
					if (i > 0) {
						writer.append(' ')
					}
					writer.append(if (node == null) "-" else "${Math.round(node.latitude * 1e5)},${Math.round(node.longitude * 1e5)}")
				}
			}
			writer.append('\n')
		}
	}
	println("${stops.size} stops, ${routes.size} routes on rails")
	layOut(routes.values, File(args[1], "laid.txt"))
}

private fun layOut(routes: Collection<TransportRoute>, out: File) {
	val rails = LineNet()
	val names = ArrayList<String>()
	val kinds = ArrayList<Int>()
	for (route in routes) {
		val (name, kind) = lineOf(route) ?: continue
		var line = names.indexOf(name)
		if (line < 0) {
			line = names.size
			names.add(name)
			kinds.add(kind)
		}
		for (way in route.forwardWays) {
			var from = -1
			for (node in way?.nodes.orEmpty()) {
				val to = if (node == null) -1 else rails.point(LineNet.spot(node.latitude, node.longitude))
				if (from >= 0 && to >= 0 && from != to) {
					val stretch = rails.stretch(from, to)
					rails.lines.setQuick(stretch, rails.lines.getQuick(stretch) or (1L shl line))
				}
				from = to
			}
		}
	}
	// As often as a phone would have to do it for a town in parts: what a computer needs for it cold, and warm
	val times = ArrayList<Long>()
	var layout = LineLayout(rails, kinds.toIntArray())
	repeat(5) {
		val began = System.nanoTime()
		layout = LineLayout(rails, kinds.toIntArray())
		layout.lay()
		times.add((System.nanoTime() - began) / 1_000_000)
	}
	val tracks = layout.tracks
	var chains = 0
	out.bufferedWriter().use { writer ->
		tracks.Joints(LongArray(tracks.size) { tracks.lines.getQuick(it) }).chains(-1L) { chain, set ->
			chains++
			writer.append(names.indices.filter { set and (1L shl it) != 0L }.map { names[it] }.sorted().joinToString(","))
			writer.append('\t')
			for (i in 0 until chain.size()) {
				val point = chain.getQuick(i)
				writer.append(if (i > 0) " " else "").append("%.6f,%.6f".format(layout.latitude(point), layout.longitude(point)))
			}
			writer.append('\n')
		}
	}
	println("${names.size} lines, ${rails.size} stretches of rails, ${tracks.size} of tracks, $chains chains, laid out in ${times.joinToString(", ")} ms")
}

/** The name and the kind of a route's line, as in EngineTransit. */
private fun lineOf(route: TransportRoute): Pair<String, Int>? {
	val ref = route.ref.orEmpty().trim().lowercase()
	val title = route.name.orEmpty().trim().lowercase()
	fun named(words: String) = ref == words || ref == "$words line" || title.startsWith("$words line") || title.startsWith("$words:")
	return when (route.type) {
		"subway" -> Pair(TUBE.firstOrNull { named(it) } ?: "metro", LineLayout.METRO)
		"light_rail" -> Pair("dlr", LineLayout.METRO)
		"tram" -> Pair("tram", LineLayout.TRAM)
		"train" -> RAIL.firstOrNull { named(it) }?.let { Pair(it, LineLayout.TRAIN) } ?: Pair("train", LineLayout.RAILWAY)
		else -> null
	}
}
