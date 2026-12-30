package net.osmand.plus.mine.privacy

import net.osmand.plus.mine.patience
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.net.ProxySelector
import java.util.concurrent.TimeUnit

/**
 * A client of OkHttp that goes online by the app's [door], and tells it whom it asks for what. After a change there it is another one, so that none of the connections of before is used
 * again. What it keeps on the phone and how many questions it asks at once stay the same. [make] is called at the first question.
 */
class DoorClient(private val door: OnlineDoor, private val make: () -> OkHttpClient.Builder) {

	private var client: OkHttpClient? = null
	private var selector: ProxySelector? = null
	private var connectMillis = 0

	@Synchronized
	fun get(): OkHttpClient {
		val now = door.selector
		val before = client
		if (before != null && selector === now) {
			return before
		}
		val own = before ?: make().addNetworkInterceptor { chain ->
			// Not for what the phone has kept: nobody is asked for that
			val url = chain.request().url
			door.sent.note(url.host, url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty())
			chain.proceed(chain.request())
		}.build().also { connectMillis = it.connectTimeoutMillis }
		before?.connectionPool?.evictAll()
		return own.newBuilder().connectionPool(ConnectionPool()).proxySelector(now)
			.connectTimeout(patience(connectMillis).toLong(), TimeUnit.MILLISECONDS).build().also {
				client = it
				selector = now
			}
	}
}
