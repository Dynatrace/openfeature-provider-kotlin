# openfeature-provider-kotlin

The official Dynatrace OpenFeature provider for Android (`com.dynatrace.openfeature:openfeature-provider-android`).

> Status: pre-release. Built on the upstream Kotlin OFREP provider
> (`dev.openfeature.kotlin.contrib.providers:ofrep-android`), which handles fetching and live updates over SSE.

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
| `requestTimeout`       | 10 s                                             |                                               |
| `httpClientEngine`     | Ktor CIO                                         | Ktor engine                                   |
| `disableSSE`           | `false`                                          | Flags change only on init and context change  |

## Development

```bash
./gradlew testDebugUnitTest
```

Needs JDK 21 to run Gradle, JDK 24 for unit tests, and an Android SDK (`sdk.dir` in `local.properties` or `ANDROID_HOME`).
