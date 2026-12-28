package net.osmand.plus.mine.engine

import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.TransportRoute
import net.osmand.data.TransportStop
import net.osmand.router.TransportStopsRouteReader
import net.osmand.util.MapUtils
import java.io.File
import java.io.RandomAccessFile

private val ON_RAILS = setOf("subway", "light_rail", "tram", "train", "monorail", "funicular")

/**
 * The lines lab: the routes on rails of OsmAnd's maps in a folder, as the map engine reads them (EngineTransit), one a line:
 * kind, number, name, colour, and its ways, each as latitudes and longitudes in 0.00001 degrees.
 */
fun main(args: Array<String>) {
	val files = File(args[0]).listFiles { file -> file.name.endsWith(".obf") }.orEmpty().sorted()
		.map { BinaryMapIndexReader(RandomAccessFile(it, "r"), it) }
	val out = File(args[1], "rails.txt")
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
	out.bufferedWriter().use { writer ->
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
	println("${stops.size} stops, ${routes.size} routes on rails, ${out.length() / 1024} kB")
}
