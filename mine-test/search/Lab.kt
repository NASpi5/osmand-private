package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

/** A text of texts.txt, with what is to come of it. */
private class Wanted(val typed: String, val name: Regex, val keys: Set<String>, val at: LatLon?, val metres: Double)

/** The search lab: what the search page of the app makes of a list of texts. See README.md. [part] of so many [parts] of them. */
private class Lab(private val host: LabHost, private val answers: OnlineAnswers, private val out: File, private val part: Int,
	private val parts: Int) {

	private var section = ""
	private var good = 0
	private var all = 0
	private val firsts = ArrayList<Long>()
	private val wrong = ArrayList<String>()

	fun run(texts: List<String>, only: String) {
		// As the app does it when its search page opens for the first time
		val warm = host.search(PlaceSearch.WARM_UP, false)
		say("The first search of all took ${warm?.millis} ms")
		var count = 0
		for (line in texts) {
			when {
				line.isBlank() || line[0] == '#' -> Unit
				line[0] == '[' -> section = line.trim('[', ']')
				line[0] == '@' -> host.here = place(line.drop(1).trim()).first
				line[0] == '*' -> if (part == 1) eachKind()
				line[0] == '?' -> if (part == 1) tellOf(line.drop(1).trim())
				line[0] == '~' -> if (part == parts) leaveOut(line.drop(1).trim())
				only.isNotEmpty() && only.split(',').none { it.trim().lowercase() in "$section | $line".lowercase() } -> Unit
				count++ % parts != part - 1 -> Unit
				line[0] == '!' -> readOdd(line.drop(1).trim())
				line[0] == '+' -> {
					// What Wikipedia has to say to half an address is not worth asking
					answers.isListing = false
					typeOut(line.drop(1).trim())
					answers.isListing = true
				}
				else -> try_(read(line))
			}
		}
		firsts.sort()
		say("\n$good of $all as wanted. First results after ${firsts.getOrNull(firsts.size / 2)} ms (median), ${firsts.lastOrNull()} ms at most")
		if (wrong.isNotEmpty()) {
			say("Not as wanted: " + wrong.joinToString(", "))
		}
	}

	/** Those that have next to none around the phone: rare, or OsmAnd knows them by another of its types. */
	private fun eachKind() {
		say("")
		for (kind in host.kinds.all) {
			val places = host.nearest(kind)
			say("kind  ${kind.title}: ${if (places.isEmpty()) "NONE" else places.size.toString()}  " + places.take(3).joinToString("; ") {
				"${host.words.nameOf(it).ifEmpty { "(no name)" }} ${"%.1f".format(Locale.US, MapUtils.getDistance(it.location, host.here) / 1000)} km" })
		}
	}

	/** All that the maps say of the places of a name: which of OsmAnd's types and keys a kind of places has to go by. */
	private fun tellOf(name: String) {
		val places = host.named(name)
		say("\nknown  $name: ${places.size} places")
		for (place in places.sortedBy { it.subType.orEmpty().let { "stop" in it || "platform" in it } }.take(3)) {
			say("       ${place.name}, ${place.subType}, ${place.travelEloNumber}, ${place.location}: " + place.additionalInfoKeys
				.filterNot { it.startsWith("name:") || it.startsWith("wiki") || it.startsWith("description") || it.startsWith("travel") || it.startsWith("content") }
				.joinToString("; ") { "$it=${place.getAdditionalInfo(it).orEmpty().take(60)}" })
		}
	}

	/** How far from each house of a street the spot is that it would get if the map did not have it: see [MissingHouse]. */
	private fun leaveOut(line: String) {
		val (street, at) = line.split(" | ").map { it.trim() }
		val here = host.here
		host.here = place(at).first
		val houses = host.numbers(street)
		host.here = here
		val metres = houses.groupBy { it.number }.mapNotNull { (number, same) ->
			val buildings = same.map { it.building }
			MissingHouse.spotOf(number, houses.filter { house -> buildings.none { it === house.building } })?.takeIf { !it.isSure }
				?.let { spot -> same.minOf { MapUtils.getDistance(it.at, spot.at) } to number }
		}.sortedBy { it.first }
		val count = houses.distinctBy { it.number }.size
		say("left out  $street: $count numbers, ${metres.size} of them placed" + if (metres.isEmpty()) "" else
			", ${metres[metres.size / 2].first.toInt()} m off (median), 90 % within ${metres[metres.size * 9 / 10].first.toInt()} m, " +
				"farthest " + metres.takeLast(3).reversed().joinToString { "No. ${it.second} by ${it.first.toInt()} m" })
	}

	private fun read(line: String): Wanted {
		val parts = line.split(" | ").map { it.trim() }
		val (at, metres) = if (parts.size > 3) place(parts[3]) else null to 0.0
		return Wanted(parts[0], Regex(parts[1], RegexOption.IGNORE_CASE), parts[2].split(',').toSet(), at, metres)
	}

	/** "51.5074,-0.1278 20000" */
	private fun place(text: String): Pair<LatLon, Double> {
		val (at, metres) = (text.split(' ') + "1000").take(2)
		return at.split(',').let { LatLon(it[0].toDouble(), it[1].toDouble()) } to metres.toDouble()
	}

	private fun try_(wanted: Wanted) {
		val typed = host.search(wanted.typed, false)
		val sent = host.search(wanted.typed, true)
		val rows = typed?.rows.orEmpty()
		val isListed = rows.take(3).any { wanted.name.matches(host.words.titleOf(it)) && isThere(it, wanted) }
		val (key, title, place) = keyOf(wanted.typed, sent)
		val isTaken = key in wanted.keys && wanted.name.matches(title) && (place == null || isThere(place, wanted))
		all++
		if (typed != null && typed.firstMillis >= 0) {
			firsts.add(typed.firstMillis)
		}
		if (isListed && isTaken) {
			good++
		} else {
			wrong.add(wanted.typed)
		}
		say("${if (isListed && isTaken) "ok   " else "WRONG"} ${wanted.typed}" + (typed?.corrected?.let { " (as \"${it.trim()}\")" }.orEmpty()) +
			"  row ${if (isListed) "yes" else "NO"}, key ${if (isTaken) "yes" else "NO"}: $key \"$title\"${place?.let { " (${host.words.detailOf(it)})" }.orEmpty()}; " +
			"first after ${typed?.firstMillis} ms, all after ${typed?.millis} ms, the key after ${sent?.millis} ms")
		say("      " + rows.take(5).joinToString("; ") { "${host.words.titleOf(it)} (${host.words.detailOf(it)})" })
	}

	/** What means nothing, or not yet. The page reads it all the same, and an empty field when one of the recents is opened. */
	private fun readOdd(text: String) {
		val isRead = try {
			host.questions.completions(host.questions.read(text))
			text.isEmpty() || host.search(text, false) != null && host.search(text, true) != null
		} catch (e: RuntimeException) {
			e.printStackTrace()
			false
		}
		all++
		if (isRead) good++ else wrong.add("\"$text\"")
		say("${if (isRead) "ok   " else "WRONG"} \"$text\" is read")
	}

	private fun isThere(place: SearchResult, wanted: Wanted): Boolean =
		wanted.at == null || place.location != null && MapUtils.getDistance(place.location, wanted.at) <= wanted.metres

	/** What the page would do: see [SearchPage]. */
	private fun keyOf(text: String, sent: Outcome?): Triple<String, String, SearchResult?> {
		val choice = sent?.choice
		return when {
			sent == null -> Triple("no end", "", null)
			sent.isAskedOnline -> Triple("online", "", null)
			choice is Choice.Open && choice.result.objectType == ObjectType.POI_TYPE -> Triple("list", host.words.titleOf(choice.result), null)
			choice is Choice.Open -> Triple("place", host.words.titleOf(choice.result), choice.result)
				.let { (key, title, place) -> host.wayOf(text, title)?.let { Triple("way", it, place) } ?: Triple(key, title, place) }
			choice is Choice.ShowAll -> {
				val places = choice.results.filter { it.`object` is Amenity }
				val best = choice.results.firstOrNull { it.objectType != ObjectType.SUGGESTION && it.objectType != ObjectType.INDEX_ITEM }
				if (places.size > 1 && (best?.`object` is Amenity || best?.objectType == ObjectType.POI_TYPE)) Triple("list", choice.title, null)
					else if (best == null) Triple("nothing", "", null) else Triple("place", host.words.titleOf(best), best)
			}
			else -> Triple("nothing", "", null)
		}
	}

	/** The text as it grows, word by word: nothing of it may take long, or all of the memory. */
	private fun typeOut(text: String) {
		val ends = text.indices.filter { text[it] == ' ' }.flatMap { listOf(it, it + 1, minOf(it + 2, text.length)) } + text.length
		var worst = 0L
		var slowest = ""
		var most = 0L
		val runtime = Runtime.getRuntime()
		for (end in ends.distinct()) {
			val part = text.take(end)
			val outcome = host.search(part, false)
			val used = (runtime.totalMemory() - runtime.freeMemory()) shr 20
			most = maxOf(most, used)
			if (outcome == null) {
				say("WRONG typed out: \"$part\" does not come to an end, $used MB")
				wrong.add(part)
				all++
				return
			}
			if (outcome.millis > worst) {
				worst = outcome.millis
				slowest = part
			}
		}
		all++
		if (worst < MOST_MILLIS) good++ else wrong.add(slowest)
		say("${if (worst < MOST_MILLIS) "ok   " else "WRONG"} typed out: \"$text\", at most $worst ms (\"$slowest\"), $most MB")
	}

	private fun say(line: String) {
		println(line)
		out.appendText(line + "\n")
	}

	private companion object {
		const val MOST_MILLIS = 6000
	}
}

/** Maps, the folder of the repo, where to write, which texts, if not all, and which part of them: "2/4". */
fun main(args: Array<String>) {
	val (maps, repo, out) = args.take(3).map(::File)
	val here = File(repo, "mine-test/search")
	val res = File(repo, "OsmAnd/res")
	val answers = OnlineAnswers(File(here, "answers.json"))
	val host = LabHost(LabMaps(maps, listOf(File(res, "values/phrases.xml"), File(res, "values-en-rGB/phrases.xml"))),
		File(repo, "OsmAnd/res-mine/raw/mine_kinds.txt"), answers)
	out.mkdirs()
	val results = File(out, "results.txt").apply { delete() }
	val (part, parts) = args.getOrElse(4) { "1/1" }.split('/').map { it.toInt() }
	Lab(host, answers, results, part, parts).run(File(here, "texts.txt").readLines(), args.getOrElse(3) { "" })
	File(out, "missing.txt").writeText(answers.missing().joinToString("") { "$it\n" })
	host.close()
	exitProcess(0)
}
