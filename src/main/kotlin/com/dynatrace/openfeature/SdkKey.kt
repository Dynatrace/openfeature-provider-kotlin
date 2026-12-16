package com.dynatrace.openfeature

/** `{token}.mobile_{geo}_{rand}.{secret}_{sha1}`. Only [publicPrefix] is safe to log. */
internal class SdkKey private constructor(
    val value: String,
    val geo: String,
    val publicPrefix: String,
) {
    val ofrepOrigin: String get() = "https://ofrep.$geo.fm.dynatrace.com"
    val metricsUrl: String get() = "https://metrics.$geo.fm.dynatrace.com/v1/metrics"

    override fun toString(): String = publicPrefix

    companion object {
        private const val PLATFORM = "mobile"
        private val FORMAT =
            Regex("^(dt[0-9]{2}\\.(web|server|mobile)_([a-z]{2,})_[a-zA-Z0-9]{10,})\\.[a-fA-F0-9]{32,}_[a-f0-9]{10,}$")
        private val PUBLIC_PREFIX = Regex("^(dt[0-9]{2}\\.(?:web|server|mobile)_[a-z]{2,}_[a-zA-Z0-9]{10,})(?:\\.|$)")

        fun parse(sdkKey: String?): SdkKey {
            val trimmed = sdkKey?.trim().orEmpty()
            require(trimmed.isNotEmpty()) { "[DynatraceProvider] key must not be null or blank" }
            val match = FORMAT.matchEntire(trimmed)
            require(match != null && match.groupValues[2] == PLATFORM) {
                "[DynatraceProvider] Invalid SDK key format (public: '${publicPrefix(trimmed)}'); " +
                    "expected a $PLATFORM key dtNN.${PLATFORM}_{geo}_{rand}.{secret}_{sha}"
            }
            return SdkKey(trimmed, geo = match.groupValues[3], publicPrefix = match.groupValues[1])
        }

        fun publicPrefix(key: String): String = PUBLIC_PREFIX.find(key)?.groupValues?.get(1) ?: "<redacted>"
    }
}
