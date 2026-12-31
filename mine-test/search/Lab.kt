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
private class Wanted(val typed: String, val name: Regex, val keys: Set<String>, val at: LatLon?, val metres: Double, val what: Regex?)

/** What the search key brings: a [place], or a list with [places], if these are known by then. */
private class Taken(val key: String, val title: String, val place: SearchResult? = null, val places: List<SearchResult> = emptyList())

/**
 * The search lab: what the search page of the app makes of a list of texts. See README.md. [part] of so many [parts] of them. [why]: where to
 * write what is behind that, for the texts that come out wrong.
 */
private class Lab(private val host: LabHost, private val answers: OnlineAnswers, private val out: File, private val why: File,
	private val part: Int, private val parts: Int) {

	private var section = ""
	private var good = 0
	private var all = 0
	private val firsts = ArrayList<Long>()

	/** Of what the list has with the key: how many texts it has something for, whose first row stays, and all of whose first three do. */
	private val withKey = IntArray(3)
	private val keyMicros = ArrayList<Long>()
	private val gone = ArrayList<String>()
	private val wrong = ArrayList<String>()
	private val early = ArrayList<String>()

	/** How many texts have something else for the search key when they are typed word by word, and those that are not as wanted then. */
	private var others = 0
	private val wrongInWords = ArrayList<String>()

	/** Those that have something else for the search key once the place was opened before. */
	private val wrongAgain = ArrayList<String>()
	private val reasons = Why { "${host.words.titleOf(it)} (${host.words.detailOf(it)}, ${fameOf(it)})" }
	private var isAllAsked = true

	fun run(texts: List<String>, only: String) {
		isAllAsked = only.isEmpty()
		// As the app does it when its search page opens for the first time
		val warm = host.search(PlaceSearch.WARM_UP, false)
		say("The first search of all took ${warm?.millis} ms")
		var count = 0
		for (line in texts) {
			when {
				line.isBlank() || line[0] == '#' -> Unit
				line[0] == '[' -> {
					section = line.trim('[', ']')
					host.isChoosing = section == ENDS
				}
				line[0] == '@' -> host.here = place(line.drop(1).trim()).first
				line[0] == '*' -> if (part == 1) eachKind()
				line[0] == '?' -> if (part == 1) tellOf(line.drop(1).trim())
				line[0] == '~' -> if (part == parts) leaveOut(line.drop(1).trim())
				line[0] == '%' -> if (part == parts && (only.isEmpty() || only in section)) host.tellThings(::say)
				only.isNotEmpty() && only.split(',').none { it.trim().lowercase() in "$section | $line".lowercase() } -> Unit
				count++ % parts != part - 1 -> Unit
				line[0] == '!' -> readOdd(line.drop(1).trim())
				line[0] == '>' -> look(line.drop(1).trim())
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
		keyMicros.sort()
		say("With the key ${withKey[0]} of ${keyMicros.size} texts have something in the list: for ${withKey[1]} the first of it stays the first, " +
			"for ${withKey[2]} all of the first $FIRST stay among those. It takes ${keyMicros.getOrNull(keyMicros.size / 2)} microseconds (median), " +
			"${keyMicros.lastOrNull()} at most")
		if (gone.isNotEmpty()) {
			say("There with the key, and not in the end: " + gone.joinToString("; "))
		}
		if (wrong.isNotEmpty()) {
			say("Not as wanted: " + wrong.joinToString(", "))
		}
		say("Typed word by word $others texts have something else for the search key" + if (wrongInWords.isEmpty()) "" else
			", and ${wrongInWords.size} are not as wanted: " + wrongInWords.joinToString(", "))
		say("Typed again once the place was opened ${wrongAgain.size} texts have something else for the search key" +
			if (wrongAgain.isEmpty()) "" else ": " + wrongAgain.joinToString(", "))
		if (early.isNotEmpty()) {
			say("Named after something else, and all the same among the first: " + early.joinToString(", "))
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
		val (at, metres) = parts.getOrNull(3)?.takeIf { it != "-" }?.let(::place) ?: (null to 0.0)
		return Wanted(parts[0], Regex(parts[1], RegexOption.IGNORE_CASE), parts[2].split(',').toSet(), at, metres,
			parts.getOrNull(4)?.let { Regex(it, RegexOption.IGNORE_CASE) })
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
		val isListed = isListed(rows, wanted)
		val taken = keyOf(wanted.typed, sent)
		val place = taken.place
		val isTaken = isTaken(taken, wanted)
		all++
		if (typed != null && typed.firstMillis >= 0) {
			firsts.add(typed.firstMillis)
		}
		typed?.let { compare(wanted.typed, it) }
		if (isListed && isTaken) {
			good++
		} else {
			wrong.add(wanted.typed)
		}
		if (!isListed || !isTaken || !isAllAsked) {
			explain(wanted.typed, typed)
			explain("${wanted.typed}, with the search key", sent)
		}
		if (rows.take(FIRST).any(::isNamedAfter) && rows.count { !isNamedAfter(it) } >= FIRST) {
			early.add(wanted.typed)
		}
		say("${if (isListed && isTaken) "ok   " else "WRONG"} ${wanted.typed}" + (typed?.corrected?.let { " (as \"${it.trim()}\")" }.orEmpty()) +
			"  row ${if (isListed) "yes" else "NO"}, key ${if (isTaken) "yes" else "NO"}: ${taken.key} \"${taken.title}\"" +
			place?.let { " (${host.words.detailOf(it)})" }.orEmpty() +
			"; first after ${typed?.firstMillis} ms, all after ${typed?.millis} ms, the key after ${sent?.millis} ms")
		say("      " + tell(rows.take(5)) + if (taken.places.isEmpty()) "" else " || ${taken.places.size} in the list: ${tell(taken.places.take(3))}")
		tryInWords(wanted, taken, isListed && isTaken)
		tryAgain(wanted.typed, taken)
	}

	/** Once more after the place, or the first of the list, was opened: it is one of the recents now, with a row above the list. The search key brings the same. */
	private fun tryAgain(text: String, once: Taken) {
		host.recent = once.place ?: once.places.firstOrNull() ?: return
		val typed = host.search(text, false)
		val sent = host.search(text, true)
		host.recent = null
		val taken = keyOf(text, sent)
		if (taken.key != once.key || taken.title != once.title || taken.places.size != once.places.size
			|| taken.place?.let(host.words::detailOf) != once.place?.let(host.words::detailOf)) {
			wrongAgain.add(text)
			say("      once it was opened: ${taken.key} \"${taken.title}\"" + taken.place?.let { " (${host.words.detailOf(it)})" }.orEmpty() +
				if (taken.places.isEmpty()) "" else " || ${taken.places.size} in the list: ${tell(taken.places.take(3))}")
			explain("$text, once it was opened", typed)
			explain("$text, once it was opened, with the search key", sent)
		}
	}

	private fun isListed(rows: List<SearchResult>, wanted: Wanted): Boolean =
		rows.take(FIRST).any { wanted.name.matches(host.words.titleOf(it)) && isThere(it, wanted) }

	private fun isTaken(taken: Taken, wanted: Wanted): Boolean = taken.key in wanted.keys && wanted.name.matches(taken.title)
		&& (taken.place == null || isThere(taken.place, wanted)) && isMeant(taken, wanted)

	/**
	 * The same once more as people type it: there is a search for what stands there after each of the words, or after half of a single one, and the
	 * list goes on from that. In the end it has to be what it was at [once].
	 */
	private fun tryInWords(wanted: Wanted, once: Taken, isRight: Boolean) {
		val text = wanted.typed
		val ends = text.indices.filter { text[it] == ' ' && text[it - 1] != ' ' }.ifEmpty { listOf(text.length / 2) }.filter { it in 1 until text.length }
		answers.isListing = false
		ends.forEachIndexed { i, end -> host.search(text.take(end), false, goesOn = i > 0) }
		answers.isListing = true
		val typed = host.search(text, false, goesOn = ends.isNotEmpty())
		val sent = host.search(text, true)
		val rows = typed?.rows.orEmpty()
		val taken = keyOf(text, sent)
		val isStill = isListed(rows, wanted) && isTaken(taken, wanted)
		val isSame = taken.key == once.key && taken.title == once.title && taken.places.size == once.places.size
		if (isStill != isRight || !isSame) {
			others++
			say("      word by word: ${if (isStill) "as wanted" else "WRONG"}, ${taken.key} \"${taken.title}\"" +
				taken.place?.let { " (${host.words.detailOf(it)})" }.orEmpty() + "; ${tell(rows.take(FIRST))}" +
				if (taken.places.isEmpty()) "" else " || ${taken.places.size} in the list: ${tell(taken.places.take(3))}")
		}
		if (isRight && !isStill) {
			wrongInWords.add(text)
			explain("$text, word by word", typed)
			explain("$text, word by word, with the search key", sent)
		}
	}

	private fun explain(text: String, outcome: Outcome?) {
		val list = outcome?.list ?: return
		why.appendText("== $text\n" + reasons.of(list).joinToString("") { "   $it\n" })
	}

	/** What is in the list with the key and what is there in the end. */
	private fun compare(text: String, outcome: Outcome) {
		keyMicros.add(outcome.foreseenMicros)
		val before = outcome.foreseen
		if (before.isEmpty()) {
			return
		}
		fun keyOf(row: SearchResult) = host.words.titleOf(row).lowercase() to (row.location?.let { MapUtils.getDistance(it, host.here).toInt() / 300 } ?: 0)
		val after = outcome.rows.map(::keyOf)
		withKey[0]++
		if (keyOf(before[0]) == after.firstOrNull()) withKey[1]++
		if (before.take(FIRST).all { keyOf(it) in after.take(FIRST) }) withKey[2]++
		before.take(FIRST).filter { keyOf(it) !in after }.takeIf { it.isNotEmpty() }?.let { gone.add("$text: ${tell(it)}") }
		say("      with the key: ${tell(before.take(FIRST))}")
	}

	private fun tell(places: List<SearchResult>): String =
		places.joinToString("; ") { "${host.words.titleOf(it)} (${host.words.detailOf(it)})" }

	/** Not the bus stop that has its name from a museum. For a list the first of it counts. */
	private fun isMeant(taken: Taken, wanted: Wanted): Boolean {
		val first = taken.place ?: taken.places.firstOrNull()
		return if (wanted.what != null) first != null && wanted.what.containsMatchIn(tell(listOf(first))) else first == null || !isNamedAfter(first)
	}

	/**
	 * "museums | British Museum | ~Benjamin Franklin House": what is to be in view of the list, with the key that is pressed and in the end, or,
	 * with a "~" before it, only in the end. With a "!" before it, it is not to be there.
	 */
	private fun look(line: String) {
		val parts = line.split(" | ").map { it.trim() }
		val outcome = host.search(parts[0], false)
		fun missing(rows: List<SearchResult>, names: List<String>) = names.filter { name ->
			rows.take(IN_VIEW).none { Regex(name, RegexOption.IGNORE_CASE).matches(host.words.titleOf(it)) } }
		val foreseen = outcome?.foreseen.orEmpty()
		val rows = outcome?.rows.orEmpty()
		val (others, wanted) = parts.drop(1).partition { it[0] == '!' }
		val (later, names) = wanted.partition { it[0] == '~' }
		val (atOnce, inTheEnd) = missing(foreseen, names) to missing(rows, names + later.map { it.drop(1) })
		val tooMany = others.map { it.drop(1) } - missing(rows, others.map { it.drop(1) }).toSet()
		val isRight = atOnce.isEmpty() && inTheEnd.isEmpty() && tooMany.isEmpty()
		all++
		if (isRight) good++ else wrong.add(parts[0])
		if (!isRight) {
			explain(parts[0], outcome)
		}
		say("${if (isRight) "ok   " else "WRONG"} ${parts[0]}  in view" + (if (isRight) "" else ", but not with the key: $atOnce, not in the end: $inTheEnd, though not wanted: $tooMany") +
			"; the key takes ${outcome?.foreseenMicros} microseconds")
		say("      with the key: ${tell(foreseen.take(IN_VIEW))}")
		say("      ${tell(rows.take(IN_VIEW))}")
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
	private fun keyOf(text: String, sent: Outcome?): Taken {
		val choice = sent?.choice
		return when {
			sent == null -> Taken("no end", "")
			sent.isAskedOnline -> Taken("online", "")
			choice is Choice.Open && isLineMeant(choice.result) -> Taken("line", host.words.titleOf(choice.result))
			choice is Choice.Open && choice.result.objectType == ObjectType.POI_TYPE -> Taken("list", host.words.titleOf(choice.result))
			choice is Choice.Open -> host.words.titleOf(choice.result).let { title ->
				host.wayOf(text, title)?.let { Taken("way", it, choice.result) } ?: Taken("place", title, choice.result) }
			// One place is wanted, and nobody but the one who asks can tell which
			choice is Choice.ShowAll && host.isChoosing -> Taken("stays", choice.title, places = choice.results)
			choice is Choice.ShowAll && choice.isToTell -> Taken("list", choice.title, places = choice.results)
			choice is Choice.ShowAll -> {
				val places = choice.results.filter { it.`object` is Amenity }
				val best = choice.results.firstOrNull { it.objectType != ObjectType.SUGGESTION && it.objectType != ObjectType.INDEX_ITEM }
				if (places.size > 1 && (best?.`object` is Amenity || best?.objectType == ObjectType.POI_TYPE)) Taken("list", choice.title, places = places)
					else if (best == null) Taken("nothing", "") else Taken("place", host.words.titleOf(best), best)
			}
			else -> Taken("nothing", "")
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
		/** So many rows are in view above the keyboard. */
		const val FIRST = 3
		/** And so many without it. */
		const val IN_VIEW = 7
		/** The texts of this section are for the start or the destination of a way. */
		const val ENDS = "An end of a way"
	}
}

/** Maps, the folder of the repo, where to write, which texts, if not all, and which part of them: "2/4". */
fun main(args: Array<String>) {
	// The app would have closed. And the lab would wait for the end of that search, and of the next one, for hours
	Thread.setDefaultUncaughtExceptionHandler { thread, e ->
		println("FAILED on the thread \"${thread.name}\": the app would have closed")
		e.printStackTrace()
		Runtime.getRuntime().halt(4)
	}
	val (maps, repo, out) = args.take(3).map(::File)
	val here = File(repo, "mine-test/search")
	val res = File(repo, "OsmAnd/res")
	val answers = OnlineAnswers(File(here, "answers.json"))
	val labMaps = LabMaps(maps, listOf(File(res, "values/phrases.xml"), File(res, "values-en-rGB/phrases.xml")))
	val host = LabHost(labMaps,
		File(repo, "OsmAnd/res-mine/raw/mine_kinds.txt"), File(repo, "OsmAnd/res-mine/raw/mine_things.txt"),
		File(repo, "OsmAnd/res-mine/raw/mine_lines.txt"), answers)
	out.mkdirs()
	val results = File(out, "results.txt").apply { delete() }
	val (part, parts) = args.getOrElse(4) { "1/1" }.split('/').map { it.toInt() }
	if (part == 1) {
		labMaps.tellKnown { line ->
			println(line)
			results.appendText(line + "\n")
		}
		labMaps.writeFame(File(out, "fame.tsv"))
	}
	val why = File(out, "why.txt").apply { delete() }
	Lab(host, answers, results, why, part, parts).run(File(here, "texts.txt").readLines(), args.getOrElse(3) { "" })
	File(out, "missing.txt").writeText(answers.missing().joinToString("") { "$it\n" })
	host.close()
	exitProcess(0)
}
