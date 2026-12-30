package net.osmand.plus.mine.search

/** Under which heading a filter stands where all of them are shown. The first one is for the parts of a trip that has places along it. */
enum class FilterGroup { WAY, HOURS, CUISINE, DIET, SERVICE, ACCESS, PAYMENT }

/** What the places of a list can be narrowed down to: "Open now", "Italian". [at]: the moment at which they are to be open, if it is one of hours. */
data class FoundFilter(val name: String, val group: FilterGroup, val at: Long? = null) {

	/** Of the parts of a trip, and of hours, one at a time is meant: another takes its place. */
	val isAlone: Boolean get() = group == FilterGroup.WAY || group == FilterGroup.HOURS
}

/** All that is asked of the places of a list. Of the cuisines any one will do, of the rest a place has to have everything. */
class FoundDemand(filters: Collection<FoundFilter>) {

	private val cuisines = filters.filter { it.group == FilterGroup.CUISINE }
	private val others = filters.filter { it.group != FilterGroup.CUISINE }

	/** Whether a place has all of it: for sure, surely not, or null where the map does not tell. [has]: the same for one filter. */
	fun isMet(has: (FoundFilter) -> Boolean?): Boolean? {
		var isSure = true
		for (filter in others) {
			when (has(filter)) {
				true -> Unit
				false -> return false
				null -> isSure = false
			}
		}
		if (cuisines.isNotEmpty()) {
			val told = cuisines.map(has)
			when {
				true in told -> Unit
				null in told -> isSure = false
				else -> return false
			}
		}
		return if (isSure) true else null
	}

	/** How much of it a place surely has. */
	fun known(has: (FoundFilter) -> Boolean?): Int =
		others.count { has(it) == true } + if (cuisines.any { has(it) == true }) 1 else 0
}
