package net.osmand.plus.mine.map

import androidx.annotation.StringRes
import net.osmand.plus.R

/** A chip below the search bar. [poiKey] is OsmAnd's POI type, [iconKey] its big map icon. */
enum class MapCategory(@StringRes val titleId: Int, val poiKey: String, val iconKey: String) {
	RESTAURANTS(R.string.mine_chip_restaurants, "restaurant", "amenity_restaurant"),
	COFFEE(R.string.mine_chip_coffee, "cafe", "amenity_cafe"),
	GROCERIES(R.string.mine_chip_groceries, "supermarket", "shop_supermarket"),
	PUBS(R.string.mine_chip_pubs, "pub", "amenity_pub"),
	HOTELS(R.string.mine_chip_hotels, "hotel", "tourism_hotel"),
	PETROL(R.string.mine_chip_petrol, "fuel", "amenity_fuel"),
	PHARMACIES(R.string.mine_chip_pharmacies, "pharmacy", "amenity_pharmacy"),
	CASH(R.string.mine_chip_cash, "atm", "amenity_atm"),
	TOILETS(R.string.mine_chip_toilets, "toilets", "amenity_toilets"),
	MUSEUMS(R.string.mine_chip_museums, "museum", "tourism_museum")
}
