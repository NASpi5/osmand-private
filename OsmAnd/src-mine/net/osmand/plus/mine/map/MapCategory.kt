package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.osmand.plus.R

/** A chip below the search bar. [poiKey] is OsmAnd's POI type. */
enum class MapCategory(@StringRes val titleId: Int, val poiKey: String, @DrawableRes val iconId: Int) {
	RESTAURANTS(R.string.mine_chip_restaurants, "restaurant", R.drawable.mine_ic_restaurant),
	COFFEE(R.string.mine_chip_coffee, "cafe", R.drawable.mine_ic_cup),
	GROCERIES(R.string.mine_chip_groceries, "supermarket", R.drawable.mine_ic_cart),
	PUBS(R.string.mine_chip_pubs, "pub", R.drawable.mine_ic_beer),
	HOTELS(R.string.mine_chip_hotels, "hotel", R.drawable.mine_ic_bed),
	PETROL(R.string.mine_chip_petrol, "fuel", R.drawable.mine_ic_pump),
	PHARMACIES(R.string.mine_chip_pharmacies, "pharmacy", R.drawable.mine_ic_pharmacy),
	CASH(R.string.mine_chip_cash, "atm", R.drawable.mine_ic_cash),
	TOILETS(R.string.mine_chip_toilets, "toilets", R.drawable.mine_ic_toilets),
	MUSEUMS(R.string.mine_chip_museums, "museum", R.drawable.mine_ic_museum)
}
