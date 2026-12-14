# openfeature-provider-kotlin

The official Dynatrace OpenFeature provider for Android (`com.dynatrace.openfeature:openfeature-provider-android`).

> Status: pre-release. Flags are fetched on initialize and on each context change. Live updates (SSE),
> the persistent cache and retries come with the upstream Kotlin OFREP provider.

## Usage

```kotlin
OpenFeatureAPI.setProviderAndWait(
    DynatraceProvider(applicationContext, "dt01.mobile_us_..."),
)
val enabled = OpenFeatureAPI.getClient().getBooleanValue("new-checkout", false)
```

The SDK key must be a `mobile` key. It is validated when the provider is constructed; an invalid key
throws `IllegalArgumentException` before any network call. Only the key's public prefix is ever logged.

If the evaluation context has no targeting key, the provider uses a random per-install `anonymousId`
(persisted in SharedPreferences) and sets `isAnonymous = true`. `anonymousId` is always sent.

## Options

| Option                 | Default                                          | Notes                                         |
| ---------------------- | ------------------------------------------------ | --------------------------------------------- |
| `apiOrigin`            | `https://ofrep.{geo}.fm.dynatrace.com`           | Bare origin                                   |
| `metricsUrl`           | `https://metrics.{geo}.fm.dynatrace.com/v1/metrics` | Full URL                                   |
| `metricsFlushInterval` | 30 s                                             | Zero or negative turns the timer off          |
| `maxCapacity`          | 5000                                             | Distinct metric buckets before an early flush |
| `requestTimeout`       | 10 s                                             |                                               |
| `httpClientEngine`     | OkHttp                                           | Ktor engine                                   |

Evaluation metrics are flushed on the timer, at capacity, on context change, on config change, when the
app goes to the background, and on shutdown.

## Development

```bash
./gradlew testDebugUnitTest
```

Needs JDK 21 to run Gradle and an Android SDK (`sdk.dir` in `local.properties` or `ANDROID_HOME`).
