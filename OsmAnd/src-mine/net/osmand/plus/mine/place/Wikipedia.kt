package net.osmand.plus.mine.place

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.annotation.WorkerThread
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.clientNameFor
import net.osmand.plus.mine.privacy.DoorClient
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/** A photo of a place, and what its licence asks to be told: who took it, and how it may be used. */
class PlacePhoto(
	/** The address of the picture at the height of the strip of photos, and at that of the screen. */
	val small: String,
	val large: String,
	/** Its width by its height. */
	val shape: Float,
	val title: String,
	val author: String,
	val licence: String,
	/** Its page at Wikimedia Commons. */
	val page: String
)

/** What Wikipedia has on a place. */
class PlaceArticle(
	/** What the place is, in the first sentences of the article. */
	val text: String,
	/** The address of the article; null for a place that has photos and no article. */
	val address: String?,
	val photos: List<PlacePhoto>
) {
	val isEmpty: Boolean get() = text.isEmpty() && photos.isEmpty()
}

/**
 * The photos of a place and a few words on it, from Wikipedia and Wikimedia Commons: OpenStreetMap links the places
 * that have an article to it. Google Maps shows both at the top of a place's sheet.
 *
 * Asked for when the sheet of such a place is pulled up, never for a place that is only tapped. Wikimedia learns
 * which article that was, as if it had been opened in a browser. A list of places found has a small picture of those
 * that are on the screen (FoundPhotos). The switch is on our settings page. What was answered is kept on the phone for
 * a day, so that a place looked at again shows at once.
 *
 * One for the whole app, at MapScreenPlugin: two of them would write to the same store on the phone.
 */
class Wikipedia(private val app: OsmandApplication) {

	// The app is not up yet when the plugins are made
	private val store by lazy { File(app.cacheDir, "wikipedia") }
	private val preferences by lazy { app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE) }

	/** By [keyOf]. */
	private val articles = LruCache<String, PlaceArticle>(MOST_ARTICLES)

	private val pictures = object : LruCache<String, ImageBitmap>(PICTURE_BYTES) {
		override fun sizeOf(address: String, picture: ImageBitmap) = picture.width * picture.height * 4
	}

	private val client by lazy {
		DoorClient(app.onlineDoor) {
			OkHttpClient.Builder()
				.cache(Cache(store, CACHE_BYTES))
				.connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
				.readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
		}
	}

	var isOn: Boolean
		get() = preferences.getBoolean(ON, true)
		set(on) = preferences.edit().putBoolean(ON, on).apply()

	/** Nothing of what has been fetched stays on the phone. An IOException if some of it does. */
	@WorkerThread
	fun forget() {
		articles.evictAll()
		pictures.evictAll()
		client.get().cache?.evictAll()
	}

	/** Whether the map links the place to an article or a photo. */
	fun knows(place: Amenity): Boolean = isOn && keyOf(place) != null

	/** What has been fetched for the place already. */
	fun known(place: Amenity): PlaceArticle? = if (isOn) keyOf(place)?.let { articles.get(it) } else null

	/** The article on the place in that language, or the one that the map links. Null when nothing came. */
	suspend fun articleOn(place: Amenity, language: String): PlaceArticle? {
		val key = keyOf(place)?.takeIf { isOn } ?: return null
		articles.get(key)?.let { return it }
		return withContext(Dispatchers.IO) {
			try {
				val link = linkOf(place, language)
				val names = async { link?.let { photoNames(it) }.orEmpty() }
				val text = link?.let { summary(it) }
				// The article's own picture is the best view of the place; then those in it, in their order
				val first = if (link != null) text?.second else place.wikidata?.ifEmpty { null }?.let { photoByNumber(it) }
				val all = listOfNotNull(first) + ownPhotos(place) + names.await()
				val article = PlaceArticle(text?.first.orEmpty(), link?.address, photos(all.distinctBy { it.replace('_', ' ') }))
				LOG.info("Place: Wikipedia has ${article.text.length} letters and ${article.photos.size} photos")
				article.also { articles.put(key, it) }
			} catch (e: IOException) {
				// Not the message, which can hold the address, and with it the place
				LOG.info("Place: nothing from Wikipedia, ${e.javaClass.simpleName}")
				null
			}
		}
	}

	/** The addresses of a small picture for each place with one of these numbers that has one. Null when nothing came. */
	suspend fun smallPhotos(numbers: List<String>): Map<String, String>? = withContext(Dispatchers.IO) {
		if (!isOn) {
			return@withContext null
		}
		try {
			val answer = json("https://www.wikidata.org/w/api.php?action=query&prop=pageimages&piprop=thumbnail%7Cname&pilimit=50" +
				"&pithumbsize=$ROW_PIXELS&titles=" + numbers.joinToString("%7C") { Uri.encode(it) } + COMMON)
			val pages = answer?.optJSONObject("query")?.optJSONArray("pages") ?: JSONArray()
			List(pages.length()) { pages.optJSONObject(it) ?: JSONObject() }.filter { isPhoto(it.optString("pageimage")) }
				.associate { it.optString("title") to it.optJSONObject("thumbnail")?.optString("source").orEmpty() }.filterValues { it.isNotEmpty() }
		} catch (e: IOException) {
			LOG.info("Places: no pictures from Wikidata, ${e.javaClass.simpleName}")
			null
		}
	}

	fun knownPicture(address: String): ImageBitmap? = pictures.get(address)

	suspend fun picture(address: String): ImageBitmap? = pictures.get(address) ?: withContext(Dispatchers.IO) {
		if (!isOn) {
			return@withContext null
		}
		try {
			ask(address) { BitmapFactory.decodeStream(it.byteStream()) }?.asImageBitmap()?.also { pictures.put(address, it) }
		} catch (e: IOException) {
			null
		}
	}

	private class Link(val language: String, val title: String) {
		val address get() = "https://$language.wikipedia.org/wiki/" + Uri.encode(title.replace(' ', '_'))
	}

	private fun keyOf(place: Amenity): String? =
		place.wikidata?.ifEmpty { null } ?: place.getAdditionalInfo(Amenity.WIKIPEDIA)?.ifEmpty { null }
			?: ownPhotos(place).firstOrNull()

	private fun linkOf(place: Amenity, language: String): Link? {
		val said = (place.getAdditionalInfo(Amenity.WIKIPEDIA + ":" + language) ?: place.getAdditionalInfo(Amenity.WIKIPEDIA))
			?.let { readLink(it, language) }
		if (said != null && said.language == language) {
			return said
		}
		// The map links the article in the language of the country: Wikidata knows the others
		return place.wikidata?.ifEmpty { null }?.let { linkByNumber(it, language) } ?: said
	}

	/** "https://en.wikipedia.org/wiki/Big_Ben", "en:Big Ben" or "Big Ben". */
	private fun readLink(text: String, language: String): Link? {
		LINK.find(text)?.let { return Link(it.groupValues[1], decode(it.groupValues[2])) }
		if ("://" in text) {
			return null
		}
		val title = PREFIXED.find(text) ?: return Link(language, text)
		return Link(title.groupValues[1], title.groupValues[2])
	}

	private fun decode(title: String): String = try {
		URLDecoder.decode(title.replace("+", "%2B"), "UTF-8")
	} catch (e: IllegalArgumentException) {
		title
	}.replace('_', ' ')

	private fun linkByNumber(number: String, language: String): Link? {
		val sites = listOf(language, "en").distinct()
		val answer = json("https://www.wikidata.org/w/api.php?action=wbgetentities&props=sitelinks&ids=" +
			Uri.encode(number) + "&sitefilter=" + sites.joinToString("%7C") { it + "wiki" } + COMMON) ?: return null
		val links = answer.optJSONObject("entities")?.optJSONObject(number)?.optJSONObject("sitelinks") ?: return null
		return sites.firstNotNullOfOrNull { site ->
			links.optJSONObject(site + "wiki")?.optString("title")?.ifEmpty { null }?.let { Link(site, it) }
		}
	}

	/** Wikidata has a photo of many places that no article is about. */
	private fun photoByNumber(number: String): String? =
		json("https://www.wikidata.org/w/api.php?action=wbgetclaims&property=P18&entity=" + Uri.encode(number) + COMMON)
			?.optJSONObject("claims")?.optJSONArray("P18")?.optJSONObject(0)?.optJSONObject("mainsnak")
			?.optJSONObject("datavalue")?.optString("value")?.ifEmpty { null }

	/** The first paragraph of the article, and the name of its picture. */
	private fun summary(link: Link): Pair<String, String?>? {
		val answer = json("https://${link.language}.wikipedia.org/w/api.php?action=query&redirects=1" +
			"&prop=extracts%7Cpageimages&exintro=1&explaintext=1&piprop=name&titles=" + Uri.encode(link.title) + COMMON)
		val page = answer?.optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0) ?: return null
		val text = page.optString("extract").lineSequence().map(::readable).firstOrNull { it.length >= LEAST_TEXT }.orEmpty()
		return text to page.optString("pageimage").ifEmpty { null }
	}

	/** Without what only the article's own page can show: how a name is spoken, a recording of it. */
	private fun readable(text: String): String =
		text.replace(SPOKEN, "").replace(Regex("\\s+([,.;])"), "$1").replace(Regex("\\s{2,}"), " ").trim()

	/** The names of the photos in the article, from its top to its end. */
	private fun photoNames(link: Link): List<String> {
		val answer = try {
			json("https://${link.language}.wikipedia.org/api/rest_v1/page/media-list/" + Uri.encode(link.title.replace(' ', '_')))
		} catch (e: IOException) {
			null
		}
		val items = answer?.optJSONArray("items") ?: return emptyList()
		return (0 until items.length()).mapNotNull { i ->
			val item = items.optJSONObject(i) ?: return@mapNotNull null
			val source = item.optJSONArray("srcset")?.optJSONObject(0)?.optString("src").orEmpty()
			val name = item.optString("title").substringAfter(':')
			// Not from an article's own store: such pictures are not free, and only the article may show them
			name.takeIf { item.optString("type") == "image" && "/wikipedia/commons/" in source && isPhoto(it) }
		}
	}

	/** Those that the map itself names. */
	private fun ownPhotos(place: Amenity): List<String> = listOfNotNull(place.wikiPhoto,
		place.getAdditionalInfo(Amenity.WIKIMEDIA_COMMONS)?.takeIf { it.startsWith(FILE) }?.removePrefix(FILE))
		.filter(::isPhoto)

	/** Drawings, logos, plans and flags are PNG and SVG files. */
	private fun isPhoto(name: String): Boolean = name.endsWith(".jpg", true) || name.endsWith(".jpeg", true)

	/** The photos of those names, with who took them. */
	private fun photos(names: List<String>): List<PlacePhoto> {
		val wanted = names.filter(::isPhoto).take(MOST_PHOTOS)
		if (wanted.isEmpty()) {
			return emptyList()
		}
		val answer = json("https://commons.wikimedia.org/w/api.php?action=query&prop=imageinfo" +
			"&iiprop=url%7Csize%7Cextmetadata&iiextmetadatafilter=Artist%7CLicenseShortName%7CObjectName" +
			"&iiurlheight=$STRIP_PIXELS&titles=" + wanted.joinToString("%7C") { Uri.encode(FILE + it) } + COMMON)
		val pages = answer?.optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
		val found = HashMap<String, PlacePhoto>()
		for (i in 0 until pages.length()) {
			val page = pages.optJSONObject(i) ?: continue
			val name = page.optString("title").removePrefix(FILE)
			page.optJSONArray("imageinfo")?.optJSONObject(0)?.let { readPhoto(name, it) }?.let { found[name] = it }
		}
		return wanted.mapNotNull { found[it.replace('_', ' ')] }
	}

	private fun readPhoto(name: String, info: JSONObject): PlacePhoto? {
		val small = info.optString("thumburl")
		val width = info.optInt("width")
		val height = info.optInt("height")
		if (small.isEmpty() || width <= 0 || height <= 0) {
			return null
		}
		val told = info.optJSONObject("extmetadata")
		fun tell(key: String) = plain(told?.optJSONObject(key)?.optString("value").orEmpty())
		return PlacePhoto(small, info.optJSONObject("responsiveUrls")?.optString("2")?.ifEmpty { null } ?: small,
			width / height.toFloat(), tell("ObjectName").ifEmpty { name.substringBeforeLast('.') }, tell("Artist"),
			tell("LicenseShortName"), info.optString("descriptionurl"))
	}

	/** Wikimedia tells names as pieces of a web page. */
	private fun plain(html: String): String {
		val text = if ('<' in html || '&' in html) HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString() else html
		return text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(MOST_LETTERS)
	}

	private fun json(address: String): JSONObject? = try {
		ask(address) { JSONObject(it.string()) }
	} catch (e: JSONException) {
		throw IOException("no answer that can be read", e)
	}

	/** What the address answers; null when there is nothing. */
	private fun <T> ask(address: String, read: (ResponseBody) -> T?): T? {
		// Wikimedia wants to know which app asks. It is the same for every phone
		val request = Request.Builder().url(address).header("User-Agent", clientNameFor(app, Uri.parse(address).host.orEmpty())).build()
		client.get().newCall(request).execute().use { response ->
			if (response.code == 404) {
				return null
			}
			if (!response.isSuccessful) {
				throw IOException("answer ${response.code}")
			}
			return response.body?.let(read)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(Wikipedia::class.java)
		const val PREFERENCES = "mapsand_places"
		const val ON = "wikipedia"
		const val FILE = "File:"
		/** What each question to Wikimedia's programs has at its end: an answer that is kept for a day. */
		const val COMMON = "&format=json&formatversion=2&maxage=86400&smaxage=86400"
		const val MOST_ARTICLES = 30
		const val MOST_PHOTOS = 10
		const val LEAST_TEXT = 40
		const val MOST_LETTERS = 80
		const val STRIP_PIXELS = 480
		/** Of the picture in a row of a list: a width that Wikimedia has ready. */
		const val ROW_PIXELS = 250
		const val PICTURE_BYTES = 40 * 1024 * 1024
		const val CACHE_BYTES = 40L * 1024 * 1024
		const val TIMEOUT_SECONDS = 8L

		val LINK = Regex("^https?://([a-z-]+)(?:\\.m)?\\.wikipedia\\.org/wiki/([^?#]+)")
		val PREFIXED = Regex("^([a-z]{2,3}(?:-[a-z]+)?):(.+)$")
		/** "(/ˈbɪɡ bɛn/ BIG BEN)", "(pronounced [paʁi])", "( listen)", "()". */
		val SPOKEN = Regex("\\s*\\((?:[^()]*(?:/[^/()]+/|\\[[^\\]()]+]|listen|pronounced|IPA)[^()]*|[\\s;,]*)\\)")
	}
}
