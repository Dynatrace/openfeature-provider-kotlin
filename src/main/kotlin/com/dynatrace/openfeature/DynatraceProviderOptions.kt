package com.dynatrace.openfeature

import io.ktor.client.engine.HttpClientEngine
import java.net.URI
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * @property apiOrigin bare origin; defaults from the key's geo.
 * @property disableSSE no live updates: flags change only on init and context change.
 */
public data class DynatraceProviderOptions(
    val apiOrigin: String? = null,
    val requestTimeout: Duration = 10.seconds,
    val httpClientEngine: HttpClientEngine? = null,
    val disableSSE: Boolean = false,
) {
    init {
        apiOrigin?.let { require(isBareOrigin(it)) { "[DynatraceProvider] apiOrigin must be a bare http(s) origin: $it" } }
    }

    private companion object {
        fun parse(url: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme in setOf("http", "https") && !it.host.isNullOrEmpty() }

        fun isBareOrigin(url: String) =
            parse(url)?.let { (it.path.isNullOrEmpty() || it.path == "/") && it.query == null && it.fragment == null } == true
    }
}
