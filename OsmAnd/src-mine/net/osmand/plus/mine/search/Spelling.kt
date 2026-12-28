package net.osmand.plus.mine.search

/** What people shorten, and how the names on the maps have it. Not "st" and "dr", which are two words each. */
internal val LONG_WORDS = mapOf("ave" to "avenue", "cl" to "close", "cres" to "crescent", "ct" to "court", "gdn" to "garden",
	"gdns" to "gardens", "grn" to "green", "grv" to "grove", "hosp" to "hospital", "jct" to "junction", "jn" to "junction",
	"mt" to "mount", "mus" to "museum", "pk" to "park", "pl" to "place", "rd" to "road", "sq" to "square", "sta" to "station",
	"stn" to "station", "ter" to "terrace", "terr" to "terrace", "uni" to "university", "univ" to "university")

/**
 * A name as the maps on the phone have it, for their search: [inLongWords], and without a "The" or an "and". "The National
 * Gallery" has none there, and "Fortnum and Mason" is "Fortnum & Mason"; OsmAnd's search wants each word, and would take one
 * that the name does not have for another place. Names that have them are found without them as well.
 */
internal fun spelledOut(text: String): String {
	val words = inLongWords(text).split(' ').filter { it.isNotEmpty() }
	val told = words.filterIndexed { i, word -> if (i == 0) !word.equals("the", ignoreCase = true) else word.lowercase() !in JOINING }
	// A space after the last word tells that it is complete, and so it is if an "and" has followed it
	return if (told.isEmpty()) text
		else told.joinToString(" ") + if (text.endsWith(' ') || words.last().lowercase() in JOINING) " " else ""
}

private val JOINING = setOf("and", "&")

/**
 * "Leicester Sq Stn" is "Leicester square station", and "Kings X" is "Kings cross". The last word may be on its way to a
 * longer one, unless a space follows it.
 */
internal fun inLongWords(text: String): String {
	val words = text.trim().split(' ').filter { it.isNotEmpty() }
	if (words.size < 2) {
		return text
	}
	val isComplete = text.endsWith(' ')
	return words.mapIndexed { i, word ->
		val short = word.lowercase().removeSuffix(".")
		when {
			// Nothing else in a name begins with it
			short == "x" && i > 0 -> "cross"
			isComplete || i < words.lastIndex -> LONG_WORDS[short] ?: word
			else -> word
		}
	}.joinToString(" ") + if (isComplete) " " else ""
}

/** One street has one key, however its name is written: "Great Russell St" is Great Russell Street. */
internal fun streetKey(name: String): String = wordsOf(inLongWords("$name ")).let { words ->
	(if (words.size > 1 && words.last() == "st") words.dropLast(1) + "street" else words).joinToString(" ") }

/**
 * What people call a shop or a bank, where that is farther from the name on it than any count of wrong letters: "maccies" is
 * McDonald's. The words of the text up to there give way to that name. "french embassy" is the Embassy of France, and "lhr"
 * is Heathrow Airport.
 */
internal fun asWritten(words: List<String>): List<String> {
	for (count in minOf(words.size, MOST_SAID) downTo 1) {
		val written = WRITTEN[wordsOf(words.take(count).joinToString(" ")).joinToString(" ")] ?: continue
		return written.split(' ') + words.drop(count)
	}
	// An empty field has none, and "near me" has none left
	val first = words.firstOrNull()?.lowercase() ?: return words
	val airport = AIRPORTS[first]
	if (airport != null && (words.size == 1 || words[1].equals("airport", ignoreCase = true))) {
		return airport.split(' ') + words.drop(2)
	}
	val country = if (words.size == 2 && words[1].equals(EMBASSY, ignoreCase = true)) COUNTRIES[first] else null
	return if (country == null) words else "$EMBASSY of $country".split(' ')
}

private val WRITTEN = mapOf(
	"WHSmith" to "wh smith, w h smith, wh smiths, w h smiths, whsmiths",
	"McDonald's" to "macdonalds, mac donalds, maccies, maccys, maccy ds, maccy d, mcds, micky ds, mickey ds",
	"Caffè Nero" to "cafe nero, cafe neros, caffe neros, nero, neros",
	"Wetherspoon" to "spoons, weatherspoon, weatherspoons, whetherspoons, jd wetherspoon, jd wetherspoons, j d wetherspoon",
	"Marks & Spencer" to "marks and sparks, marks sparks, marks and spencers, marks spencers",
	"Tesco" to "tescos, big tesco, big tescos, large tesco", "Asda" to "asdas", "Lidl" to "lidls", "Aldi" to "aldis", "Sainsbury's" to "sainsburies, sainos",
	"Co-op" to "co op, the co op, cooperative food", "Starbucks" to "star bucks, starbs, starbies",
	"Domino's" to "dominoes, dominoes pizza, domino pizza", "KFC" to "kentucky fried chicken, kfcs", "Burger King" to "bk, burgerking",
	"Pret A Manger" to "prets, pret manger", "Five Guys" to "5 guys", "Wagamama" to "wagamamas, waga mama",
	"Travelodge" to "travel lodge, travellodge", "TK Maxx" to "tk max, t k maxx, tj maxx, tkmax",
	"Superdrug" to "super drug, super drugs", "Currys" to "currys pc world, pc world", "Timpson" to "timpsons", "Boots" to "boots the chemist",
	"Holland & Barrett" to "holland and barrets, holland barrat, holland barret", "Apple Store" to "apple shop", "LEGO Store" to "lego shop",
	"M&M's" to "m and m world, m m world, mm world, mms world, m and m store",
	// There is a Leinster Square as well, which is a letter nearer
	"Leicester Square" to "leister square, leister sq, liester square",
	"Warner Bros. Studio Tour London" to "harry potter studio, harry potter studios, harry potter studio tour, harry potter tour, " +
		"harry potter world, warner brothers studio, warner brothers studios, warner bros studio, warner bros studios, warner bros studio tour",
	"Platform 9¾" to "platform 9 3 4, platform 9 and 3 4, platform 9 and three quarters, platform nine and three quarters, platform 9 34"
).flatMap { (name, said) -> said.split(", ").map { wordsOf(it).joinToString(" ") to name } }.toMap()

private val MOST_SAID = WRITTEN.keys.maxOf { it.count { letter -> letter == ' ' } + 1 }

/** The codes on a boarding pass and a suitcase, but for those that are the beginning of something else: Manchester's is "man". */
private val AIRPORTS = mapOf("lhr" to "Heathrow", "lgw" to "Gatwick", "stn" to "Stansted", "ltn" to "Luton", "lcy" to "London City",
	"bhx" to "Birmingham", "lpl" to "Liverpool John Lennon", "lba" to "Leeds Bradford", "ncl" to "Newcastle International", "brs" to "Bristol",
	"jfk" to "John F. Kennedy International", "ewr" to "Newark Liberty International", "lax" to "Los Angeles International",
	"sfo" to "San Francisco International", "yyz" to "Toronto Pearson International", "cdg" to "Paris Charles de Gaulle",
	"bcn" to "Barcelona", "agp" to "Málaga", "pmi" to "Palma de Mallorca", "ibz" to "Ibiza", "fco" to "Rome Fiumicino",
	"mxp" to "Milan Malpensa", "muc" to "Munich", "zrh" to "Zurich", "gva" to "Geneva", "cph" to "Copenhagen", "osl" to "Oslo",
	"dxb" to "Dubai International", "hkg" to "Hong Kong International", "hnd" to "Haneda", "nrt" to "Narita International"
).mapValues { "${it.value} Airport" }

private const val EMBASSY = "embassy"

/** Those that have an embassy in the capital of another, and no high commission: the maps go by the name of the country. */
private val COUNTRIES = mapOf("american" to "the United States", "argentine" to "Argentina", "argentinian" to "Argentina", "austrian" to "Austria",
	"belgian" to "Belgium", "brazilian" to "Brazil", "bulgarian" to "Bulgaria", "chilean" to "Chile", "chinese" to "China",
	"colombian" to "Colombia", "croatian" to "Croatia", "cuban" to "Cuba", "czech" to "the Czech Republic", "danish" to "Denmark",
	"dutch" to "the Netherlands", "egyptian" to "Egypt", "filipino" to "the Philippines", "finnish" to "Finland", "french" to "France",
	"german" to "Germany", "greek" to "Greece", "hungarian" to "Hungary", "indonesian" to "Indonesia", "iranian" to "Iran",
	"iraqi" to "Iraq", "irish" to "Ireland", "israeli" to "Israel", "italian" to "Italy", "japanese" to "Japan", "korean" to "Korea",
	"lebanese" to "Lebanon", "mexican" to "Mexico", "moroccan" to "Morocco", "norwegian" to "Norway", "peruvian" to "Peru",
	"philippine" to "the Philippines", "polish" to "Poland", "portuguese" to "Portugal", "romanian" to "Romania", "russian" to "Russia",
	"saudi" to "Saudi Arabia", "serbian" to "Serbia", "slovak" to "Slovakia", "spanish" to "Spain", "swedish" to "Sweden",
	"swiss" to "Switzerland", "thai" to "Thailand", "turkish" to "Turkey", "ukrainian" to "Ukraine", "vietnamese" to "Vietnam")

/** "Baker Street 221b" is 221b Baker Street: in England the number of a house goes first, and so the maps have it. */
internal fun withNumberFirst(words: List<String>): List<String> {
	val isAddress = words.size > 2 && HOUSE_NUMBER.matches(words.last()) && isRoad(words[words.size - 2])
		&& words.none { it !== words.last() && it.any { letter -> letter.isDigit() } }
	return if (isAddress) listOf(words.last()) + words.dropLast(1) else words
}

/** Many a street ends so: "road", "Ave." */
internal fun isRoad(word: String): Boolean = word.lowercase().removeSuffix(".") in STREETS

private val HOUSE_NUMBER = Regex("\\d{1,4}[a-zA-Z]?")
private val STREETS = setOf("street", "st", "road", "rd", "lane", "ln", "avenue", "ave", "square", "sq", "place", "pl", "gardens", "gdns",
	"terrace", "crescent", "cres", "close", "drive", "dr", "way", "row", "hill", "court", "mews", "grove", "walk", "yard")
