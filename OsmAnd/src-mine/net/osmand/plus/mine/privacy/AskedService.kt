package net.osmand.plus.mine.privacy

import androidx.annotation.StringRes
import net.osmand.plus.R

/** What the services are asked for: a part of the page on privacy for each. */
enum class ServiceGroup(@StringRes val title: Int) {
	MAP(R.string.mine_privacy_map),
	SEARCH(R.string.mine_privacy_search),
	WAYS(R.string.mine_privacy_ways),
	LINKS(R.string.mine_privacy_links)
}

/**
 * Who the app asks, in the order of the page on privacy, and what that page says of each: what for, who that is, what they get, what they keep, and how it is without them.
 * Whoever changes what is sent changes the words here as well.
 *
 * [policy]: where a service tells itself what it keeps. [hosts]: its servers, also all of a name that ends so.
 */
enum class AskedService(
	val group: ServiceGroup,
	@StringRes val title: Int, @StringRes val purpose: Int, @StringRes val who: Int, @StringRes val gets: Int, @StringRes val keeps: Int, @StringRes val without: Int,
	val policy: String, private vararg val hosts: String
) {
	OPEN_FREE_MAP(ServiceGroup.MAP,
		R.string.mine_asked_openfreemap, R.string.mine_asked_openfreemap_for, R.string.mine_asked_openfreemap_who, R.string.mine_asked_openfreemap_gets,
		R.string.mine_asked_openfreemap_keeps, R.string.mine_asked_openfreemap_without, "https://openfreemap.org/privacy/", "openfreemap.org"),
	ESRI(ServiceGroup.MAP,
		R.string.mine_asked_esri, R.string.mine_asked_esri_for, R.string.mine_asked_esri_who, R.string.mine_asked_esri_gets,
		R.string.mine_asked_esri_keeps, R.string.mine_asked_esri_without, "https://www.esri.com/en-us/privacy/privacy-statements/privacy-statement", "arcgisonline.com"),
	PHOTON(ServiceGroup.SEARCH,
		R.string.mine_asked_photon, R.string.mine_asked_photon_for, R.string.mine_asked_photon_who, R.string.mine_asked_photon_gets,
		R.string.mine_asked_photon_keeps, R.string.mine_asked_photon_without, "https://www.komoot.com/privacy", "komoot.io"),
	WIKIPEDIA(ServiceGroup.SEARCH,
		R.string.mine_asked_wikipedia, R.string.mine_asked_wikipedia_for, R.string.mine_asked_wikipedia_who, R.string.mine_asked_wikipedia_gets,
		R.string.mine_asked_wikipedia_keeps, R.string.mine_asked_wikipedia_without, "https://foundation.wikimedia.org/wiki/Legal:Data_retention_guidelines",
		"wikipedia.org", "wikimedia.org", "wikidata.org"),
	OPEN_STREET_MAP(ServiceGroup.SEARCH,
		R.string.mine_asked_osm, R.string.mine_asked_osm_for, R.string.mine_asked_osm_who, R.string.mine_asked_osm_gets,
		R.string.mine_asked_osm_keeps, R.string.mine_asked_osm_without, "https://osmfoundation.org/wiki/Privacy_Policy", "nominatim.openstreetmap.org"),
	POSTCODES(ServiceGroup.SEARCH,
		R.string.mine_asked_postcodes, R.string.mine_asked_postcodes_for, R.string.mine_asked_postcodes_who, R.string.mine_asked_postcodes_gets,
		R.string.mine_asked_postcodes_keeps, R.string.mine_asked_postcodes_without, "https://terms.ideal-postcodes.co.uk/website/privacy", "postcodes.io"),
	TFL(ServiceGroup.WAYS,
		R.string.mine_asked_tfl, R.string.mine_asked_tfl_for, R.string.mine_asked_tfl_who, R.string.mine_asked_tfl_gets,
		R.string.mine_asked_tfl_keeps, R.string.mine_asked_tfl_without, "https://tfl.gov.uk/corporate/privacy-and-cookies/", "tfl.gov.uk"),
	TRANSITOUS(ServiceGroup.WAYS,
		R.string.mine_asked_transitous, R.string.mine_asked_transitous_for, R.string.mine_asked_transitous_who, R.string.mine_asked_transitous_gets,
		R.string.mine_asked_transitous_keeps, R.string.mine_asked_transitous_without, "https://transitous.org/privacy/", "transitous.org"),
	FOSSGIS(ServiceGroup.WAYS,
		R.string.mine_asked_fossgis, R.string.mine_asked_fossgis_for, R.string.mine_asked_fossgis_who, R.string.mine_asked_fossgis_gets,
		R.string.mine_asked_fossgis_keeps, R.string.mine_asked_fossgis_without, "https://routing.openstreetmap.de/about.html", "valhalla1.openstreetmap.de"),
	NATIONAL_RAIL(ServiceGroup.WAYS,
		R.string.mine_asked_rail, R.string.mine_asked_rail_for, R.string.mine_asked_rail_who, R.string.mine_asked_rail_gets,
		R.string.mine_asked_rail_keeps, R.string.mine_asked_rail_without, "https://raildata.org.uk/", "raildata.org.uk"),
	TOMTOM(ServiceGroup.WAYS,
		R.string.mine_asked_tomtom, R.string.mine_asked_tomtom_for, R.string.mine_asked_tomtom_who, R.string.mine_asked_tomtom_gets,
		R.string.mine_asked_tomtom_keeps, R.string.mine_asked_tomtom_without, "https://www.tomtom.com/privacy/", "tomtom.com"),
	OSMAND(ServiceGroup.LINKS,
		R.string.mine_asked_osmand, R.string.mine_asked_osmand_for, R.string.mine_asked_osmand_who, R.string.mine_asked_osmand_gets,
		R.string.mine_asked_osmand_keeps, R.string.mine_asked_osmand_without, "https://osmand.net/help-online/privacy-policy/", "osmand.net"),
	GOOGLE(ServiceGroup.LINKS,
		R.string.mine_asked_google, R.string.mine_asked_google_for, R.string.mine_asked_google_who, R.string.mine_asked_google_gets,
		R.string.mine_asked_google_keeps, R.string.mine_asked_google_without, "https://policies.google.com/privacy", "goo.gl", "google.com");

	/** [server]: as [SentLately] names it. */
	fun has(server: String): Boolean = hosts.any { server == it || server.endsWith(".$it") }
}
