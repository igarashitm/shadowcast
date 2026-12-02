package io.github.igarashitm.shadowcast.net

import java.io.IOException
import java.net.ProtocolException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * Shared HTTP setup. Shadowcast keeps Android's default of refusing cleartext traffic, but podcast
 * audio often passes through analytics redirects that point at `http://` URLs (BBC episodes end at
 * an http Triton Digital address, for example), and those hosts usually serve https too. So
 * redirects are followed here instead of by OkHttp, upgrading every hop to https; the publisher's
 * redirect chain is still followed as published.
 *
 * Hosts [Cleartext] permits stay on http (none in release builds).
 */
object Http {
    const val USER_AGENT = "Shadowcast/0.1 (Android podcast app)"

    fun client(upgrade: (HttpUrl) -> HttpUrl = ::toHttps): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(HttpsRedirects(upgrade))
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun toHttps(url: HttpUrl, cleartextPermitted: (String) -> Boolean = Cleartext.permitted): HttpUrl = if (
        url.scheme != "http" ||
        cleartextPermitted(url.host)
    ) {
        url
    } else {
        url.newBuilder().scheme("https").apply { if (url.port == 80) port(443) }.build()
    }
}

/** Follows up to [MAX_REDIRECTS] redirects, passing every target through [upgrade]. */
class HttpsRedirects(private val upgrade: (HttpUrl) -> HttpUrl) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request().let { it.newBuilder().url(upgrade(it.url)).build() }
        var response = chain.proceed(request)
        var prior: Response? = null
        var count = 0
        while (response.isRedirect) {
            val location = response.header("Location")?.let { response.request.url.resolve(it) } ?: break
            if (++count > MAX_REDIRECTS) {
                response.close()
                throw ProtocolException("Too many redirects (more than $MAX_REDIRECTS)")
            }
            prior = response.newBuilder().priorResponse(prior).build().also { response.close() }
            request = request.newBuilder().url(upgrade(location)).build()
            response = try {
                chain.proceed(request)
            } catch (e: IOException) {
                throw IOException("Couldn't follow the redirect to ${location.host}: ${e.message}", e)
            }
        }
        return if (prior == null) response else response.newBuilder().priorResponse(prior).build()
    }

    private companion object {
        const val MAX_REDIRECTS = 10
    }
}
