package net.osmand.plus.mine.search

import net.osmand.search.core.SearchResult
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier

/**
 * What a [SearchList] thinks of all that was found, part by part, by the names that its code has for these: to see why a text
 * comes out as it does. [describe]: the words for a place.
 */
internal class Why(private val describe: (SearchResult) -> String) {

	fun of(list: SearchList): List<String> {
		val values = SearchList::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.name !in LEFT_OUT }.map { field ->
			field.isAccessible = true
			field.name.removeSuffix(LAZY) to { field.get(list).let { if (it is Lazy<*>) it.value else it } }
		}
		val answers = SearchList::class.java.declaredMethods.filter { it.parameterCount == 0 && it.returnType == java.lang.Boolean.TYPE && it.name.startsWith("is") }
			.map { method ->
				method.isAccessible = true
				method.name to { method.invoke(list) }
			}
		// By which of its words the engine has found what is likely
		val words = "likelyBy" to { (values.first { it.first == "likely" }.second() as List<*>).take(3).map { "${(it as SearchResult).spatialResult}" } }
		return (values + answers + words).distinctBy { it.first }.sortedBy { it.first }.mapNotNull { (name, value) ->
			val told = try {
				tell(value())
			} catch (e: InvocationTargetException) {
				"${e.targetException}"
			} catch (e: RuntimeException) {
				"$e"
			}
			told?.let { "$name = $it" }
		}
	}

	/** Null for what is nothing, or no. */
	private fun tell(value: Any?): String? = when (value) {
		null, false -> null
		is SearchResult -> describe(value)
		is Chain -> "${value.title}, ${value.places.size} places"
		is Pair<*, *> -> "${value.first}: ${tell(value.second)}"
		is Collection<*> -> if (value.isEmpty()) null else "${value.size}: " + value.take(MOST).joinToString("; ") { tell(it).orEmpty() }
		is String, is Boolean, is Number, is Question -> "$value".ifEmpty { null }
		// A sight: the place, whether it goes by just the name, and how much Wikipedia has to say on it
		else -> value.javaClass.declaredFields.map { field ->
			field.isAccessible = true
			field.get(value)
		}.takeIf { all -> all.any { it is SearchResult } }?.joinToString(" ") { tell(it) ?: "-" }
	}

	private companion object {
		const val LAZY = "\$delegate"
		const val MOST = 12
		val LEFT_OUT = setOf("Companion", "kinds", "words", "finds", "around", "asTyped", "ranking", "typed", "onlineAt")
	}
}
