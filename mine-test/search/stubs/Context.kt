package android.content

/** The app as [net.osmand.plus.mine.search.OnlineSearch] knows it: with the settings that it comes with. */
class Context {
	val applicationContext: Context? get() = this

	fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferences()

	companion object {
		const val MODE_PRIVATE = 0
	}
}

class SharedPreferences {
	fun getBoolean(key: String, other: Boolean): Boolean = other
	fun getString(key: String, other: String?): String? = other
	fun edit(): Editor = Editor()

	class Editor {
		fun putBoolean(key: String, value: Boolean): Editor = this
		fun putString(key: String, value: String?): Editor = this
		fun remove(key: String): Editor = this
		fun apply() = Unit
	}
}
