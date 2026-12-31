package net.osmand.plus.mine.search

import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.LatLon
import net.osmand.data.Street
import net.osmand.plus.mine.transit.AllLines
import net.osmand.plus.mine.transit.NamedLine
import net.osmand.plus.mine.transit.TflLines
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import net.osmand.util.OpeningHoursParser
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** What a search came to. */
internal class Outcome(
	/** The rows above the list and those of the list. */
	val rows: List<SearchResult>,
	val corrected: String?,
	/** What the search key does. Null for a text that is only typed. */
	val choice: Choice?,
	/** The app would have asked OpenStreetMap's service for the name. */
	val isAskedOnline: Boolean,
	val millis: Long,
	val firstMillis: Long,
	/** What the list has with the key, before the maps are asked, and how long that takes. */
	val foreseen: List<SearchResult>,
	val foreseenMicros: Long,
	/** What the rows are from, if there was a list. */
	val list: SearchList?
)

/** Runs the searches of the app on a computer, one after the other, from wherever the phone is said to be. */
internal class LabHost(private val maps: LabMaps, kindsFile: File, thingsFile: File, linesFile: File, private val answers: OnlineAnswers) : SearchHost {

	private val thread = Executors.newSingleThreadExecutor { Thread(it, "search page") }
	private val asker = Executors.newSingleThreadScheduledExecutor { Thread(it, "online") }
	private val reader = Executors.newSingleThreadExecutor { Thread(it, "nearest") }
	override val kinds = PlaceKinds({ kindsFile.inputStream() }, { thingsFile.inputStream() })
	private val lines = TflLines { linesFile.bufferedReader() }
	private val search = PlaceSearch(kinds, maps.known::nearly) { block -> thread.execute(block) }

	var here = LabMaps.HERE

	override val questions = Questions(kinds)
	override val ways = Ways(questions)
	override val words = LabWords()
	override val services = OnlineSearch(android.content.Context(), answers)
	override val world = WorldPlaces(answers, maps::covers)
	override val photon = Photon(android.content.Context(), answers)
	/** The text is for an end of a way, and not for the map. */
	override var isChoosing = false
	override var above = emptyList<RowAbove>()

	/** What was opened before: it has a row above the list for each text that it fits. */
	var recent: SearchResult? = null

	/** The threads that ask and read look at it too. */
	@Volatile
	private var current: TypedSearch? = null
	private var outcome = CompletableFuture<Outcome>()
	private var isSubmitted = false
	private var isReading = 0
	private var isAskedOnline = false
	private var rows = emptyList<SearchResult>()
	private var corrected: String? = null
	private var began = 0L
	private var firstMillis = -1L
	private var foreseen = emptyList<SearchResult>()
	private var foreseenMicros = 0L
	private var list: SearchList? = null

	/** The search for the letters before. */
	private var last: TypedSearch? = null

	override var online = Online.OFF
		set(value) {
			field = value
			isAskedOnline = isAskedOnline || value == Online.ASKING
		}

	override var isSearching = false
		set(value) {
			field = value
			endIfDone()
		}

	override var mayTell = true
		private set

	/** Null if it does not come to an end. [goesOn]: the text is the last one with more to it, and the list has that still. */
	fun search(text: String, submitted: Boolean, goesOn: Boolean = false): Outcome? {
		val waited = CompletableFuture<Outcome>()
		thread.execute {
			rows = emptyList()
			corrected = null
			isAskedOnline = false
			isSubmitted = submitted
			isReading = 0
			firstMillis = -1
			foreseen = emptyList()
			foreseenMicros = 0
			list = null
			outcome = waited
			began = System.nanoTime()
			if (!submitted && !goesOn) {
				// Each text is typed into an empty field
				ways.clear()
				last = null
			}
			begin(text, submitted)
		}
		return try {
			waited.get(MOST_SECONDS, TimeUnit.SECONDS)
		} catch (e: TimeoutException) {
			null
		} finally {
			thread.submit {
				current = null
				search.cancel()
			}.get()
		}
	}

	/** As the page does it: the key takes a kind of places at once, and home and work. */
	private fun begin(text: String, submitted: Boolean, isAgain: Boolean = false) {
		mayTell = isToBeTold(text)
		val question = if (isChoosing) questions.read(text) else ways.read(text)
		val areLines = !isChoosing && !question.isRoute && !question.isNearMe && isLondon()
		val named = if (areLines) lines.of(text) else emptyList()
		val meant = (if (areLines && lines.areAllMeant(text)) listOf(toRow(AllLines, "Tube and train status")) else emptyList()) + named.filter { it.isMeant }.map(::toRow)
		above = (meant + rowsAbove(question) + named.filter { !it.isMeant }.map(::toRow)).map { RowAbove(words.titleOf(it), it) } +
			listOfNotNull(recent?.let(::toRecent)?.takeIf { question.name.isNotEmpty() && NameRanking(question.name).fits(it.title) })
		val own = ownPlace(question.name)
		if (submitted && meant.isNotEmpty()) {
			carryOut(Choice.Open(meant.first()), question.wishes)
		} else if (submitted && question.kind != null && question.where.isEmpty() && !question.isMaybeName && !question.isRoute && !isChoosing) {
			carryOut(Choice.Open(words.rowOf(question.kind, question, null)), question.wishes)
		} else if (submitted && own != null && (question.from.isEmpty() || ways.isStartKnown(question, true))) {
			carryOut(Choice.Open(own), question.wishes)
		} else {
			// It has to be known before it starts: what it asks for looks at once whether it is still wanted
			val typed = TypedSearch(this, if (submitted) text.trim() + " " else text, submitted)
			current = typed
			if (!submitted) {
				if (!isAgain) {
					foresee(typed)
				}
				last = typed
			}
			typed.start()
		}
	}

	/** As the app has it: see Tfl.covers. */
	private fun isLondon(): Boolean = here.latitude in 51.2..51.8 && here.longitude in -1.05..0.45

	private fun toRow(line: NamedLine): SearchResult = toRow(line, line.line.title)

	private fun toRow(thing: Any, title: String): SearchResult = SearchResult().apply {
		objectType = ObjectType.POI_TYPE
		`object` = thing
		localeName = title
	}

	private fun foresee(typed: TypedSearch) {
		val from = System.nanoTime()
		if (typed.foresee(last)) {
			foreseen = rows
		}
		foreseenMicros = (System.nanoTime() - from) / 1000
		// How soon the maps have something is counted by itself
		firstMillis = -1
	}

	override fun again(text: String, submitted: Boolean, began: Long) = begin(text, submitted, isAgain = true)

	/** Two that everybody knows. */
	override fun ownPlace(name: String): SearchResult? = OWN[name.lowercase()]?.let { at ->
		SearchResult().apply {
			objectType = ObjectType.FAVORITE
			localeName = name.lowercase().replaceFirstChar { it.uppercase() }
			location = at
		}
	}

	/** "King's Cross > Heathrow Airport by TRANSIT", if the text asks for a way that begins somewhere else. */
	fun wayOf(text: String, end: String): String? {
		val question = ways.read(text)
		if (!question.isRoute || question.from.isEmpty() && question.travel == null) {
			return null
		}
		val start = if (question.from.isEmpty()) "here" else ways.startOf(question)?.let(words::titleOf) ?: "nowhere"
		return "$start > $end" + question.travel?.let { " by $it" }.orEmpty()
	}

	fun nearest(kind: PlaceKind): List<Amenity> = reader.submit(Callable { maps.nearest(kind, here) }).get()

	/** The numbers of a street, in each of its parts around here. */
	fun numbers(street: String): List<HouseNumber> = search(street, false)?.rows.orEmpty()
		.filter { it.`object` is Street && words.titleOf(it).equals(street, ignoreCase = true) && MapUtils.getDistance(it.location, here) <= STREET_METRES }
		.flatMap { MissingHouse.numbersOf(it) }

	/** Where one gets each of the things that people want to have: see [LabThings]. */
	fun tellThings(say: (String) -> Unit) = reader.submit { LabThings(kinds.allThings, maps).tell(say) }.get()

	fun named(name: String): List<Amenity> = reader.submit(Callable { maps.named(name, here) }).get()

	fun close() = listOf(thread, asker, reader).forEach { it.shutdownNow() }

	/** What stands there with the key that is pressed: see [QuickRows]. */
	private fun rowsAbove(question: Question): List<SearchResult> {
		if (isChoosing) {
			return listOfNotNull(ownPlace(question.name))
		}
		val kind = question.kind
		val completions = questions.completions(question).map { words.rowOf(it.kind!!, it, null) }
		if (kind != null && question.where.isEmpty()) {
			return listOf(words.rowOf(kind, question, null)) + completions
		}
		return (listOfNotNull(ownPlace(question.name)) + completions +
			kinds.begunBy(question.name).take(2).map { words.rowOf(it, question, null) }).distinctBy(words::titleOf)
	}

	/** As [RecentPlaces] has it: by its name, where it is, and its number at Wikidata. */
	private fun toRecent(place: SearchResult): RowAbove = words.titleOf(place).let { title ->
		RowAbove(title, SearchResult().apply {
			objectType = ObjectType.RECENT_OBJ
			localeName = title
			location = place.location
		}, (place.`object` as? Amenity)?.wikidata?.ifEmpty { null })
	}

	private fun millis(): Long = (System.nanoTime() - began) / 1_000_000

	private fun endIfDone() {
		if (!isSubmitted && !isSearching && isReading == 0) {
			end(null)
		}
	}

	private fun end(choice: Choice?) {
		outcome.complete(Outcome(above.map { it.result } + rows, corrected, choice, isAskedOnline, millis(), firstMillis,
			foreseen, foreseenMicros, list))
	}

	override fun around(isNearMe: Boolean): LatLon = here

	override val middle: LatLon get() = here

	override fun language(): String = "en"

	override fun isCurrent(search: TypedSearch): Boolean = current === search

	/** What still comes in once all is over is nobody's concern. */
	override fun post(block: () -> Unit) {
		if (!thread.isShutdown) {
			thread.execute(block)
		}
	}

	override fun ask(pause: Long, question: () -> Unit) {
		asker.schedule(Runnable { question() }, pause, TimeUnit.MILLISECONDS)
	}

	override fun isLate(search: TypedSearch) = Unit

	override fun known(name: String, around: LatLon): List<KnownPlace> = maps.known.named(name, around)

	override fun knownOf(kind: PlaceKind, around: LatLon, within: Double?): List<KnownPlace> = maps.known.ofKind(kind, around, within)

	override fun chain(name: String): String? = maps.known.chain(name)

	override fun find(name: String, around: LatLon, typing: Boolean, corrects: Boolean, onFound: (Found) -> Unit) =
		search.find(maps.core, spelledOut(name), around, NameLanguages("en", "", false), typing, corrects, onFound)

	override fun findNearest(kind: PlaceKind, wishes: Set<Wish>, spot: LatLon?, isNearMe: Boolean,
		onFound: (places: List<Amenity>, isOnWay: Boolean) -> Unit) {
		isReading++
		val asked = outcome
		reader.execute {
			// Of what a place has the lab reads its hours only: the words for the rest are the app's
			val places = maps.nearest(kind, spot ?: here).filter { Wish.OPEN_NOW !in wishes || isOpenNow(it) == true }
			thread.execute {
				onFound(places, false)
				// The next text does not wait for this one's places
				if (outcome === asked) {
					isReading--
					endIfDone()
				}
			}
		}
	}

	private fun isOpenNow(place: Amenity): Boolean? {
		val hours = OpeningHoursParser.parseOpenedHours(place.openingHours?.ifBlank { null } ?: return null) ?: return null
		return if (hours.rules.isNullOrEmpty() || hours.rules.any { it is OpeningHoursParser.UnparseableRule }) null
			else hours.isOpenedForTime(Calendar.getInstance())
	}

	/** The lab has no tiles. Where the phone would look in them it finds nothing. */
	override fun findInTiles(name: String, at: LatLon, isCancelled: () -> Boolean): List<Amenity>? = if (maps.covers(at)) null else emptyList()

	override fun toResult(place: Amenity): SearchResult = SearchResult(SearchPhrase.emptyPhrase(maps.core.searchSettings)).apply {
		objectType = ObjectType.POI
		`object` = place
		localeName = words.nameOf(place)
		location = place.location
	}

	override fun show(list: SearchList, corrected: String?, isFirst: Boolean) {
		this.list = list
		rows = list.rows.toMutableList().apply { list.chain?.let { add(minOf(list.chainAt, size), toRow(it)) } }
		this.corrected = corrected
		if (firstMillis < 0 && rows.isNotEmpty()) {
			firstMillis = millis()
		}
	}

	/** The page has a row for a chain above the list: "Tesco, see all on the map". */
	private fun toRow(chain: Chain): SearchResult = SearchResult().apply {
		objectType = ObjectType.POI_TYPE
		`object` = chain
		localeName = chain.title
	}

	override fun carryOut(choice: Choice, wishes: Set<Wish>) = end(choice)

	override fun report(told: String, parts: String) = Unit

	/** The words of the rows, as [QuickRows] and [RowTexts] have them. */
	inner class LabWords : SearchWords {

		/** As on a phone in English: Wien is Vienna there. */
		fun nameOf(place: Amenity): String = place.getName(language(), false).orEmpty()
			.ifEmpty { place.getAdditionalInfo(Amenity.BRAND) ?: place.getAdditionalInfo(Amenity.OPERATOR).orEmpty() }

		override fun titleOf(result: SearchResult): String = when (val thing = result.`object`) {
			is KindSearch -> thing.title
			is OnlinePlace -> thing.name
			is Amenity -> nameOf(thing).ifEmpty { thing.subTypeStr }
			else -> when (result.objectType) {
				ObjectType.HOUSE -> "${result.localeName} ${result.localeRelatedObjectName.orEmpty().substringBefore(" (")}".trim()
				ObjectType.STREET -> result.localeName.orEmpty().substringBefore(" (")
				ObjectType.LOCATION -> result.location?.let { String.format(Locale.US, "%.5f, %.5f", it.latitude, it.longitude) }.orEmpty()
				else -> result.localeName.orEmpty()
			}
		}

		/** What it is and how far away: "museum, 1.2 km". */
		fun detailOf(result: SearchResult): String {
			val what = when (val thing = result.`object`) {
				is KindSearch -> return "kind"
				is NamedLine, is AllLines -> return "line"
				is Chain -> return "chain of ${thing.places.size}"
				is OnlinePlace -> if (thing.isPostcode) "postcode" else "world: ${thing.detail}"
				is Amenity -> thing.subType.orEmpty()
				is City -> thing.type.name.lowercase()
				is Street -> "street"
				else -> (if (MissingHouse.isAbout(result)) "about here, " else "") + result.objectType?.name?.lowercase().orEmpty()
			}
			val metres = result.location?.let { MapUtils.getDistance(it, here) } ?: return what
			return what + ", " + if (metres < 1000) "${metres.toInt()} m" else String.format(Locale.US, "%.1f km", metres / 1000)
		}

		override fun rowOf(kind: PlaceKind, question: Question, near: SearchResult?): SearchResult {
			val title = (if (near != null) titleAt(kind.title, near, !question.isBeside) else if (question.isNearMe) "${kind.title} near me" else kind.title) +
				question.wishes.joinToString("") { " ${it.words}" }
			return SearchResult().apply {
				objectType = ObjectType.POI_TYPE
				`object` = KindSearch(kind, title, "", near?.location, KindSearch.CLOSE_ZOOM, question.wishes)
				localeName = title
			}
		}

		override fun titleAt(title: String, place: SearchResult, isInside: Boolean): String =
			"$title ${if (isInside && isToBeIn(place)) "in" else "near"} ${titleOf(place)}"
	}

	private companion object {
		val OWN = mapOf("home" to LatLon(51.5299, -0.1270), "work" to LatLon(51.5055, -0.0754))
		const val MOST_SECONDS = 60L
		const val STREET_METRES = 2500.0
	}
}
