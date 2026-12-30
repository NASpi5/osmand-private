package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

/**
 * Looks for the place where a [way] begins, as if its name had been typed alone and sent off: what the search key would take is
 * meant. At first with what the phone has, so that nobody waits for a service online to see where the way may end.
 * [isAsked]: it may be an address that only such a service knows.
 */
internal class StartSearch(private val host: SearchHost, private val way: Question, private val isAsked: Boolean,
	private val isWanted: () -> Boolean, private val onFound: (SearchResult?) -> Unit) : SearchHost by host {

	private lateinit var search: TypedSearch

	override var asksWorld = false
		private set
	override val asksFar: Boolean get() = asksWorld && isAsked && host.asksFar
	override val above = emptyList<RowAbove>()
	override val isChoosing = true
	override var online = Online.OFF
		set(value) {
			field = if (asksWorld && isAsked) value else Online.OFF
		}
	override var isSearching = false

	fun start() {
		val own = host.ownPlace(way.from)
		if (own != null) onFound(own) else look()
	}

	private fun look() {
		search = TypedSearch(this, "${way.from} ", true)
		search.start()
	}

	override fun isCurrent(search: TypedSearch): Boolean = search === this.search && isWanted()

	override fun show(list: SearchList, corrected: String?, isFirst: Boolean) = Unit

	override fun onNothingHere() = Unit

	override fun carryOut(choice: Choice, wishes: Set<Wish>) {
		val place = placeOf(choice)
		if (place == null && !asksWorld && services.isOn) {
			asksWorld = true
			look()
		} else {
			onFound(place)
		}
	}

	/** Of several by that name the nearest, and nothing that has only some of the words. */
	private fun placeOf(choice: Choice): SearchResult? {
		val places = when (choice) {
			is Choice.Open -> listOf(choice.result)
			is Choice.ShowAll -> choice.results.filter(NameRanking(choice.title)::fits)
			else -> emptyList()
		}
		return places.filter { it.location != null && it.objectType?.hasLocation() == true }
			.minByOrNull { MapUtils.getDistance(it.location, around(false)) }
	}

	override fun report(told: String, parts: String) = LOG.info("Search page: where a way begins, $told")

	private companion object {
		val LOG = PlatformUtil.getLog(StartSearch::class.java)
	}
}
