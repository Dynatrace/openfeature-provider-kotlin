package com.dynatrace.openfeature

import io.ktor.client.engine.HttpClientEngine
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * @property apiOrigin bare origin; defaults from the key's geo.
 * @property metricsUrl full URL; defaults from the key's geo.
 * @property metricsFlushInterval zero or negative disables only the timer.
 * @property maxCapacity distinct metric buckets before an early flush.
 */
public data class DynatraceProviderOptions(
    val apiOrigin: String? = null,
    val metricsUrl: String? = null,
    val metricsFlushInterval: Duration = 30.seconds,
    val maxCapacity: Int = 5_000,
    val requestTimeout: Duration = 10.seconds,
    val httpClientEngine: HttpClientEngine? = null,
) {
    init {
        apiOrigin?.let { require(isBareOrigin(it)) { "[DynatraceProvider] apiOrigin must be a bare http(s) origin: $it" } }
        metricsUrl?.let { require(isHttpUrl(it)) { "[DynatraceProvider] metricsUrl must be an http(s) URL: $it" } }
        require(maxCapacity > 0) { "[DynatraceProvider] maxCapacity must be positive" }
    }

    private companion object {
        fun parse(url: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme in setOf("http", "https") && !it.host.isNullOrEmpty() }

        fun isHttpUrl(url: String) = parse(url) != null

        fun isBareOrigin(url: String) =
            parse(url)?.let { (it.path.isNullOrEmpty() || it.path == "/") && it.query == null && it.fragment == null } == true
    }
}
