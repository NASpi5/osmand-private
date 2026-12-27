package net.osmand.plus.mine.search

import android.content.Context
import android.content.Intent
import android.net.Uri

/** A link to a place, as a row of the search page. */
class PlaceLink(val address: Uri) {

	/** Where it leads: "maps.app.goo.gl". */
	val site: String get() = address.host ?: address.scheme.orEmpty()
}

/**
 * Finds the link to a place in what was pasted into the search field: the link alone, or with the name and the address that
 * Google Maps puts before it when a place is shared. It is followed as if it had been tapped in the message that it came
 * with, so all the links that this app opens are good for it.
 */
class PastedLink(private val context: Context) {

	fun find(text: String): PlaceLink? {
		val link = LINK.find(text)?.value?.trimEnd('.', ',', ';', '"', '>') ?: return null
		val address = Uri.parse(if (SCHEME.containsMatchIn(link)) link else "https://$link").normalizeScheme()
		return PlaceLink(address).takeIf { intent(it).resolveActivity(context.packageManager) != null }
	}

	fun follow(link: PlaceLink) = context.startActivity(intent(link))

	private fun intent(link: PlaceLink) = Intent(Intent.ACTION_VIEW, link.address).setPackage(context.packageName)

	private companion object {
		val SCHEME = Regex("^(https?://|geo:)", RegexOption.IGNORE_CASE)
		/** A browser hands out Google's without the "https://" when only a part of the address was copied. */
		val LINK = Regex("""(https?://|geo:|maps\.app\.goo\.gl/|goo\.gl/maps/|(www\.|maps\.)?google\.[a-z.]{2,6}/maps/)\S+""",
			RegexOption.IGNORE_CASE)
	}
}
