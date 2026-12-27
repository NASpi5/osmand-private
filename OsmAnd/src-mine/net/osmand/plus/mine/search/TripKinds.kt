package net.osmand.plus.mine.search

import net.osmand.plus.settings.backend.ApplicationMode

/** What one stops for on a trip with [mode], by the titles in mine_kinds.txt. */
internal fun PlaceKinds.forTrip(mode: ApplicationMode): List<PlaceKind> = when {
	mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> ON_FOOT
	mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> BY_BICYCLE
	else -> BY_CAR
}.mapNotNull { named(it) }

private val BY_CAR = listOf("Petrol stations", "EV charging", "Car parks", "Toilets", "Coffee", "Takeaways", "Restaurants", "Groceries")
private val BY_BICYCLE = listOf("Bike parking", "Bike shops", "Bike pumps", "Drinking water", "Coffee", "Groceries", "Toilets", "Pubs")
private val ON_FOOT = listOf("Coffee", "Groceries", "Toilets", "Drinking water", "Cash machines", "Pharmacies", "Restaurants", "Pubs")
