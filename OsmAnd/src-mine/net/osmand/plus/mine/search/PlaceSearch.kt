package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.data.LatLon
import net.osmand.search.SearchUICore
import net.osmand.search.SearchUICore.SearchResultCollection
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.search.core.spatial.SpatialTextSearchAPI
import net.osmand.util.MapUtils

/** What a search has found so far. */
class Found(
	/** Best first: see [NameRanking]. */
	val results: List<SearchResult>,
	/** Nothing more comes. */
	val finished: Boolean,
	/** The text these were found by: the one asked for, or its corrected spelling. */
	val searched: String,
	/** [searched] is the corrected spelling of the text asked for. */
	val corrected: Boolean,
	/** Since the search was asked for. */
	val millis: Long,
	/** Where the time went: each part of the engine's searches and when it ended, a new search after "|". */
	val parts: String = "",
	/** How many of the first [results] have the name that was searched, and how many of those begin with it. */
	val fitting: Int = 0,
	val beginning: Int = 0,
	/** How many of the first [results] have the name, or are what the engine would show first without it. */
	val likely: Int = 0,
	/** Of a [corrected] text what has that in its name as it was typed. */
	val asTyped: List<SearchResult> = emptyList()
) {
	/** Without those that only have a word of the text here and there. */
	val best: List<SearchResult> get() = results.take(likely)
}

/** What has a name before the road there has it. Abbey Road is no bridge, though a part of it is on one. */
internal val STREET_PLACES = setOf("square", "attraction", "park", "garden", "marketplace", "mall")

/** The languages of names: the app's, the map's, and whether names of other scripts come in Latin letters. */
class NameLanguages(val app: String, val map: String, val transliterate: Boolean)

/**
 * Searches the offline maps for a typed text, and once more with its spelling corrected where the first
 * search says so: what [PlaceFinder] runs in the app. A new search stops the one before it. Nothing of
 * Android in here, so that the search lab (mine-test/search) runs the very same search on a computer.
 * [kinds]: people look for places by their words, though the maps may not have them. [nearly]: the name that is meant by a misspelt one,
 * if many people look for that around there: see [KnownPlaces]. [post] runs a block on the thread that asks for the searches.
 */
internal class PlaceSearch(private val kinds: PlaceKinds, private val nearly: (String, LatLon) -> Meant?, private val post: (() -> Unit) -> Unit) {

	/** What a part of the engine's searches is called in the timings: the app knows its own parts by name. */
	var nameOf: (Any?) -> String? = { null }

	private var current: Run? = null

	/** True once there was a search: see [WARM_UP]. */
	var isWarm = false
		private set

	// The last correction, by the text that was asked for
	private var misspelt: String? = null
	private var correct: String? = null

	// What the last text found while it was typed
	private var typed: String? = null
	private var typedFinds = emptyList<SearchResult>()

	/**
	 * Calls [onFound], on the thread of [post], with everything found so far. [typing]: the search key was
	 * not pressed yet, so the spelling is corrected only where the text finds nothing by its name; without it,
	 * every misspelled word is corrected. None is unless it [corrects]: then a text that nothing goes by is known to be no name
	 * after one search.
	 */
	fun find(core: SearchUICore, text: String, around: LatLon, languages: NameLanguages, typing: Boolean, corrects: Boolean,
		onFound: (Found) -> Unit) {
		cancel()
		isWarm = true
		if (typing) {
			typed = null
		}
		val run = Run(core, text, around, languages, typing, corrects, onFound)
		current = run
		// A misspelling that was corrected while it was typed stays corrected at the search key: the search
		// of the correction may not have finished, and the key stops it
		val known = correct?.takeIf { !typing && misspelt == text.trim() }
		run.search(known ?: text)
	}

	fun cancel() {
		current?.cancelled = true
		current = null
	}

	/** One text asked for: its search, and the searches of its corrected spellings. */
	private inner class Run(
		private val core: SearchUICore,
		private val asked: String,
		private val around: LatLon,
		private val languages: NameLanguages,
		private val typing: Boolean,
		private val corrects: Boolean,
		private val onFound: (Found) -> Unit
	) {
		@Volatile
		var cancelled = false

		private val began = System.nanoTime()

		/**
		 * What the list has by now. The search key asks for the last word as a whole one, and that alone finds an Ecuadorian "Cañar"
		 * where the list begins with Canary Wharf.
		 */
		private val before = typedFinds.takeIf { !typing && typed == asked.trim() }.orEmpty()

		// When each part of the engine's searches ended. Written by the search thread, read after its last word
		private val parts = StringBuffer()

		// Only the thread of [post] touches these
		private val tried = hashSetOf(asked.trim())
		private var uncorrected: NameRanking.Ranked? = null
		// Of a last word of one letter or two: whether the engine is asked without it, and whether both ways were tried
		private var isCut = isBeginning(asked)
		private var isCutTried = false
		// The last word can be a whole one or the beginning of one: whether the other of the two was tried as well, and the
		// correction that the first of them has, kept back until then
		private var otherTried = false
		private var kept: String? = null
		// The spellings of names the text may have been written from hearing, and those of them searched
		private val said = (saidAs(asked) + listOfNotNull(joined(asked), asSaint(asked)) + withoutDouble(asked)).iterator()
		private val saidTried = hashSetOf<String>()

		/** The text is on its way to a kind of places, and right as far as it goes: "chemis" is not to become "chimes" for one letter. */
		private val isKindBegun = typing && kinds.begunBy(asked).isNotEmpty()

		/** What everybody around here knows by a name that is written much like the text. A "resturant" is no name. */
		private val near: Meant? by lazy {
			asked.trim().takeIf { corrects && !isKindBegun && kinds.wanted(it) == null && kinds.misspelt(it) == null }?.let { nearly(it, around) }
		}

		fun search(text: String) {
			if (text.none(Char::isLetterOrDigit)) {
				// No place is called "'", and the engine would go through all that have one in their names
				post {
					if (!cancelled) {
						onFound(Found(emptyList(), true, text, false, millis()))
					}
				}
				return
			}
			tried.add(text.trim())
			core.updateSettings(core.searchSettings
				.setOriginalLocation(around)
				.setLangs(languages.app, languages.map, languages.transliterate)
				.resetSearchTypes()
				.setEmptyQueryAllowed(false)
				.setSortByName(false)
				.setRadiusLevel(1))
			core.resetPhrase()
			core.search(if (isCut) withoutEnd(text) else asStreet(text), false, Pass(text))
		}

		/** One search of the engine. */
		private inner class Pass(private val text: String) : ResultMatcher<SearchResult> {

			private val ranking = NameRanking(text)
			private val house = MissingHouse(text, around, typing)

			// Only the search thread touches these
			private var found: SearchResultCollection? = null
			private var fresh = ArrayList<SearchResult>()

			override fun publish(result: SearchResult): Boolean {
				when (result.objectType) {
					ObjectType.SEARCH_STARTED -> parts.append(if (parts.isEmpty()) "" else " | ")
					ObjectType.FILTER_FINISHED, ObjectType.PARTIAL_LOCATION -> Unit
					ObjectType.SEARCH_API_REGION_FINISHED -> if (fresh.isNotEmpty()) {
						show(withFresh(result), false)
					}
					ObjectType.SEARCH_API_FINISHED -> {
						parts.append(nameOf(result.`object`) ?: result.`object`?.javaClass?.simpleName ?: "part").append(' ')
							.append(fresh.size).append(" at ").append(millis()).append(", ")
						if (fresh.isNotEmpty()) {
							found = withFresh(result)
							fresh = ArrayList()
							show(found, false)
						}
					}
					ObjectType.SEARCH_FINISHED -> show(found, true)
					else -> fresh.add(asPlace(result))
				}
				return !cancelled
			}

			/**
			 * A building with a name of its own is on the map as a place and as a house, and the engine makes one of the two and
			 * calls it by its number: "30" for 30 St Mary Axe. The place is what was asked for, if that is its name. The same with
			 * the end of a street that has an article, and the other street there: "St Martin's Place" for Charing Cross Road. And
			 * Trafalgar Square is the square before it is the road around that, and Seven Sisters a part of London before it is a ward.
			 */
			private fun asPlace(result: SearchResult): SearchResult {
				val place = result.spatialResult?.unitedObject?.syntheticAmenity ?: return result
				val name = result.localeName.orEmpty().substringBefore(" (")
				val isPlace = when (result.objectType) {
					ObjectType.HOUSE -> true
					ObjectType.STREET -> !ranking.fits(name) || wordsOf(place.name.orEmpty()) == wordsOf(name)
						&& place.subType.orEmpty().split(';').any { it in STREET_PLACES || it == BRIDGE && name.endsWith(" Bridge") }
					ObjectType.BOUNDARY -> isTown(place)
					else -> false
				}
				if (!isPlace || !ranking.fits(place.name.orEmpty()) && !(result.objectType == ObjectType.HOUSE && ranking.isLedBy(place.name.orEmpty()))) {
					return result
				}
				return result.apply {
					objectType = ObjectType.POI
					`object` = place
					localeName = place.getName(languages.app, languages.transliterate)
					otherNames = place.getOtherNames(languages.transliterate, localeName)
					cityName = place.getCityFromTagGroups(languages.app)
					localeRelatedObjectName = null
					relatedObject = null
				}
			}

			override fun isCancelled(): Boolean = cancelled

			/** [marker] tells which of the engine's searches the fresh results came from. */
			private fun withFresh(marker: SearchResult): SearchResultCollection {
				val sorted = marker.`object` is SpatialTextSearchAPI
				val part = SearchResultCollection(marker.requiredSearchPhrase, sorted)
					.addSearchResults(fresh, !sorted, true)
				return found?.combineWithCollection(part, !sorted, true) ?: part
			}

			private fun show(collection: SearchResultCollection?, finished: Boolean) {
				// The engine keeps most of what it finds back for "Show more". Its order is that of what it shows first
				val results = house.with(collection?.currentSearchResults.orEmpty()).filterNot(::isNeedless)
				val ranked = ranking.rank(withBefore(results).sortedBy { it.spatialSearchVisibleLevel })
				// Of a name that is about to be corrected nothing is shown as it stands
				val isDoubtful = isDoubtful(ranked)
				post {
					if (!cancelled) {
						if (finished) finish(ranked, isDoubtful) else if (!isDoubtful) tell(ranked, false)
					}
				}
			}

			/**
			 * What goes by the text as it stands is hardly known, and one slip away from it is what everybody knows: "holburn" is Holborn, though
			 * there is a Holburne Close, and "marleybone" is Marylebone, though that is how a café there writes it.
			 */
			private fun isDoubtful(ranked: NameRanking.Ranked): Boolean {
				val known = near?.place
				if (text.trim() != asked.trim() || known == null) {
					return false
				}
				// The road at Russell Square is on the map as "Russel Square"
				fun isMisspelt(place: SearchResult) = place.objectType == ObjectType.STREET && MapUtils.getDistance(place.location, known.location) <= BESIDE_METRES
				val there = ranked.results.take(ranked.fitting).filter { isPlace(it) && !isNamedAfter(it) && !isMisspelt(it) }
				// A Farrington Place on the edge of London is no reason to leave a "farrington" as it is, with Farringdon next door
				fun isMeant(place: SearchResult) = isNotable(place) || distanceTo(place) < distanceTo(known)
				return there.none { place -> ranking.isNamed(place) && (isHere(place) || isNotable(place)) || ranking.begins(place) && isNotable(place) && isHere(place) }
					&& there.count { ranking.leads(it) && isHere(it) && isMeant(it) } < LEAST_NAMED
			}

			private fun isHere(place: SearchResult): Boolean = distanceTo(place) <= HERE_METRES

			private fun distanceTo(place: SearchResult): Double = place.location?.let { MapUtils.getDistance(it, around) } ?: 0.0

			private fun withBefore(results: List<SearchResult>): List<SearchResult> {
				if (before.isEmpty() || text.trim() != asked.trim()) {
					return results
				}
				fun keyOf(place: SearchResult) = listOf(place.objectType, place.localeName, place.location?.latitude, place.location?.longitude)
				val there = results.map(::keyOf).toHashSet()
				return results + before.filter { keyOf(it) !in there }
			}

			private fun finish(ranked: NameRanking.Ranked, isDoubtful: Boolean) {
				if (!corrects) {
					return tell(ranked, true)
				}
				if (isDoubtful) {
					uncorrected = ranked
					return search(withEnd(near?.name.orEmpty(), text))
				}
				val results = ranked.results
				val isCorrection = text.trim() != asked.trim()
				// A café on a street that somebody has misspelt on the map is no reason to leave a "wimbeldon" as it is
				val fitting = results.take(ranked.fitting).filter { isPlace(it) && ranking.fitsByName(it) }
				val fits = fitting.isNotEmpty()
				if ((!fits || !isCut && ranked.beginning == 0) && !isCutTried && !isCorrection && withoutEnd(text) != text) {
					// The other way: "co op" as it stands, and "wembley st" as the beginning of a stadium, though there is a St Joseph's
					isCut = !isCut
					isCutTried = true
					search(text)
					return
				}
				// The list has what begins with "waitr", and the engine knows no such word: the key was pressed too early
				val isBegun = fitting.any { place -> before.any { it === place } }
				var next = correction(results, fits, isBegun)
				val other = if (typing) asWhole(fits, next) else asBegun(fits, results)
				if (other != null) {
					kept = next
					next = other
				} else if (text != asked && !isCorrection) {
					// Of the two the whole word's spelling goes first
					val first = kept?.takeIf { it.trim() !in tried && !fits }
					next = if (typing) next ?: first else first ?: next
					kept = null
				}
				when {
					next != null -> {
						// What the uncorrected text found stays in the list, until the correction has found more
						if (!isCorrection && uncorrected == null) {
							uncorrected = ranked
						}
						search(next)
					}
					// A correction that finds no place gives way to what the text itself found
					text != asked && results.none(::isPlace) && uncorrected?.results?.any(::isPlace) == true -> tellUncorrected()
					// A name as it may be said is a guess: one that finds nothing by its name is no correction
					text.trim() in saidTried && !fits -> tellUncorrected()
					else -> tell(ranked, true)
				}
			}

			private fun tellUncorrected() {
				val ranked = uncorrected
				if (typing) {
					typed = asked.trim()
					typedFinds = ranked?.results.orEmpty()
				}
				onFound(Found(ranked?.results.orEmpty(), true, asked, false, millis(), parts.toString(), ranked?.fitting ?: 0,
					ranked?.beginning ?: 0, ranked?.likely ?: 0))
			}

			private fun tell(ranked: NameRanking.Ranked, finished: Boolean) {
				val isCorrection = text.trim() != asked.trim()
				if (isCorrection && finished) {
					misspelt = asked.trim()
					correct = text
				}
				if (typing && finished) {
					typed = asked.trim()
					typedFinds = if (isCorrection) emptyList() else ranked.results
				}
				onFound(Found(ranked.results, finished, text, isCorrection, millis(), if (finished) parts.toString() else "",
					ranked.fitting, ranked.beginning, ranked.likely, uncorrected?.takeIf { isCorrection }?.run { results.take(fitting) }.orEmpty()))
			}

			/**
			 * The text with its last word taken as a whole one, to search next, or null. A last word that is
			 * still being typed is the beginning of many names ("gardn" of Gardner), and the engine corrects only
			 * a word that names next to nothing: "covent gardn" found nothing by its name and was left at that.
			 * [fits]: it does find a place by its name. [corrected] is the spelling the engine suggests with the last word as a
			 * beginning, if any.
			 */
			private fun asWhole(fits: Boolean, corrected: String?): String? {
				if (otherTried || text.endsWith(' ') || text.trim() != asked.trim() || fits || withoutEnd(text) != text) {
					return null
				}
				// A correction that leaves the last word as it is has it right as a beginning ("britsh mus").
				// One that changes it guesses at the name it begins ("tate modrn" came out as "tate mornington"):
				// the whole word's spelling is asked first
				val typedLast = text.substringAfterLast(' ')
				if (corrected != null && corrected.trim().substringAfterLast(' ').equals(typedLast, ignoreCase = true)) {
					return null
				}
				otherTried = true
				return text.trimEnd() + " "
			}

			/**
			 * The text with its last word taken as the beginning of one, to search next, or null. The search key says that the word
			 * is complete, but with "paddin" it was pressed too early, and what was in the list by then is meant.
			 */
			private fun asBegun(fits: Boolean, results: List<SearchResult>): String? {
				val last = text.trim().substringAfterLast(' ')
				if (otherTried || !text.endsWith(' ') || text.trim() != asked.trim() || fits || last.length < LEAST_BEGUN
					|| before.isNotEmpty() || results.any(ranking::answers)) {
					return null
				}
				otherTried = true
				return text.trimEnd()
			}

			/** The corrected spelling to search next, or null. [isBegun]: the last word is the beginning of one that places have in their names. */
			private fun correction(results: List<SearchResult>, fits: Boolean, isBegun: Boolean): String? {
				if (isKindBegun) {
					return null
				}
				// What is only a guess itself is right as it stands, or not at all: "soho pizza" in one word is none for "Szpecesz"
				val suggested = if (text.trim() in saidTried) null
					else results.firstOrNull { it.objectType == ObjectType.SUGGESTION }?.localeName?.trim()?.let(::withKnown)
				// While it is typed, a text that finds a place by its name is taken as it stands, and so is one that was not typed to its end
				if (!suggested.isNullOrEmpty() && tried.size <= MAX_CORRECTIONS && !((typing || isBegun || !text.endsWith(' ')) && fits)) {
					withEnd(suggested, text).takeIf { it.trim() !in tried }?.let { return it }
				}
				return if (fits) null else saidNext()
			}

			/** The engine knows no "farmacia" and tells of a "farmhouse": not a slip of who typed it. In the list that would stand for something of the name. */
			private fun isNeedless(result: SearchResult): Boolean = result.objectType == ObjectType.SUGGESTION && result.localeName?.trim().orEmpty().let { suggested ->
				!suggested.equals(text.trim(), ignoreCase = true) && withKnown(suggested).equals(text.trim(), ignoreCase = true) }

			/** The spelling with the words that need none as they were typed: a "tesla charger" is no "charter". */
			private fun withKnown(suggested: String): String {
				val words = text.trim().split(' ')
				val others = suggested.split(' ')
				return if (words.size != others.size) suggested
					else words.indices.joinToString(" ") { if (words[it] != others[it] && kinds.isWord(words[it])) words[it] else others[it] }
			}

			/**
			 * The next spelling of a name the text may have been written from hearing, or null. The engine
			 * corrects only a word that names next to nothing, and "lester" names an avenue: "lester square"
			 * found that avenue and a kind of place, and nothing by its name.
			 */
			private fun saidNext(): String? {
				while (said.hasNext()) {
					val guess = said.next()
					// Two words made one: that is as unfinished as the second one was
					val next = if (' ' in guess || asked.endsWith(' ')) withEnd(guess, asked) else guess
					if (next.trim() !in tried) {
						saidTried.add(next.trim())
						return next
					}
				}
				return null
			}
		}

		private fun millis(): Long = (System.nanoTime() - began) / 1_000_000
	}

	companion object {
		/**
		 * The first search of all reads what the later ones find in memory, and a slow phone takes seconds for that. So one that nobody
		 * asked for goes ahead of it: for a kind, as these read a bit of everything, and one with not too many places.
		 */
		const val WARM_UP = "library"

		// The text asked for counts as one of those tried
		private const val MAX_CORRECTIONS = 3

		/** So many of a name are no slip on the map. */
		private const val LEAST_NAMED = 2
		private const val HERE_METRES = 100_000.0
		private const val BESIDE_METRES = 500.0
		private const val LEAST_BEGUN = 2
		private const val LEAST_BEFORE_END = 3

		private const val BRIDGE = "bridge"
		private val SMALL_WORDS = setOf("of", "de", "la", "le", "on", "in", "at", "to")

		/** Of two letters, and all there more often than the beginning of something: "great russell st". */
		private val SHORT_WORDS = setOf("st", "rd", "sq", "ct", "ln", "mt", "ft", "uk", "eu", "bp", "kx", "hq", "tv", "pc")

		private fun isPlace(result: SearchResult): Boolean = result.objectType != ObjectType.SUGGESTION

		// How England's towns on "-cester" are written, after what is left of them when they are said
		private val CESTER = listOf("icester", "ucester", "cester")
		private const val SAID_STEM_MOST = 4
		private const val LEAST_DOUBLE = 6
		private val TWICE = Regex("([b-df-hj-np-tv-z])\\1", RegexOption.IGNORE_CASE)
		private const val JOINED_FIRST_MOST = 5
		private const val JOINED_REST_LEAST = 3

		/**
		 * [text] with a word on "-ster" written as the town it may be: "lester" is Leicester, "gloster"
		 * Gloucester, "bister" Bicester. Three or four letters apart, which no count of edits reaches.
		 */
		fun saidAs(text: String): List<String> {
			val words = text.trim().split(' ').filter { it.isNotEmpty() }
			val at = words.indexOfFirst {
				it.length in 5..SAID_STEM_MOST + 4 && it.endsWith("ster", ignoreCase = true)
					&& !it.endsWith("cester", ignoreCase = true)
			}
			if (at < 0) {
				return emptyList()
			}
			val stem = words[at].dropLast(4)
			// "Wooster" is Worcester
			val towns = if (stem.endsWith("oo")) listOf(stem.dropLast(1) + "rcester") else CESTER.map { stem + it }
			return towns.map { town -> words.toMutableList().also { it[at] = town }.joinToString(" ") }
		}

		/** "saint pauls" is St Paul's on the maps of England, and "st malo" is Saint-Malo in France. */
		fun asSaint(text: String): String? = when {
			text.startsWith("saint ", ignoreCase = true) -> "st " + text.drop(6)
			text.startsWith("st ", ignoreCase = true) -> "saint " + text.drop(3)
			text.startsWith("st. ", ignoreCase = true) -> "saint " + text.drop(4)
			else -> null
		}

		/**
		 * "roseberry avenue" is Rosebery Avenue. To the engine a name that is there elsewhere, as Roseberry Gardens is, is no misspelling, and which letters are there
		 * twice is what people are least sure of.
		 */
		fun withoutDouble(text: String): List<String> {
			val words = text.trim().split(' ').filter { it.isNotEmpty() }
			return if (words.size < 2 || !isRoad(words.last())) emptyList()
				else words.indices.toList().dropLast(1).filter { words[it].length >= LEAST_DOUBLE }.mapNotNull { at -> TWICE.find(words[at])?.let { twice ->
					words.toMutableList().also { it[at] = words[at].removeRange(twice.range.last, twice.range.last + 1) }.joinToString(" ") } }
		}

		/** "mc donalds" and "pizza express" as they are written on the shops: McDonald's, PizzaExpress. But an "EE shop" is no "e-shop". */
		fun joined(text: String): String? {
			val words = text.trim().split(' ').filter { it.isNotEmpty() }
			return if (words.size == 2 && words[0].length in 2..JOINED_FIRST_MOST && words[1].length >= JOINED_REST_LEAST && !isStore(words[1]))
				words.joinToString("") else null
		}

		/**
		 * The text without a last word of one letter or two, if there is one. So few letters begin more names than the engine reads,
		 * so it takes them for a word: with "british m" the British Museum was gone that "british" had found, and with "kings cr"
		 * King's Cross. Without them it is there, and [NameRanking] knows what goes on with an "m".
		 */
		fun withoutEnd(text: String): String {
			val words = text.trim().split(' ')
			val last = words.last()
			// "tower of l" as well as "british m"
			val before = words.dropLast(1).dropLastWhile { it.lowercase() in SMALL_WORDS }
			return if (last.length <= 2 && last.all { it.isLetter() } && before.isNotEmpty() && before.last().length >= LEAST_BEFORE_END)
				words.dropLast(1).joinToString(" ") + " " else text
		}

		/** The engine takes an "st" for a street in the name of a street alone: with "goodge st" the station Goodge Street was gone. */
		fun asStreet(text: String): String {
			val words = text.trim().split(' ')
			return if (words.size < 2 || !words.last().removeSuffix(".").equals("st", ignoreCase = true)) text
				else words.dropLast(1).joinToString(" ") + " street" + if (text.endsWith(' ')) " " else ""
		}

		/** Whether that last word is rather the beginning of one. */
		fun isBeginning(text: String): Boolean = withoutEnd(text) != text && text.trim().substringAfterLast(' ').lowercase() !in SHORT_WORDS

		/**
		 * [suggested], ending as [text] ends where its last word is still the same: a last word that is
		 * still being typed ("britsh mus") stays one, and a corrected one is a whole word, as is every word
		 * before a space.
		 */
		fun withEnd(suggested: String, text: String): String {
			val typedLast = text.substringAfterLast(' ')
			val beingTyped = typedLast.isNotEmpty() && suggested.substringAfterLast(' ').equals(typedLast, ignoreCase = true)
			return if (beingTyped) suggested else "$suggested "
		}
	}
}
