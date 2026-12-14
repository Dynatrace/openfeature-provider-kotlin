# Contributing

## Prerequisites

- JDK 21 to run Gradle (the library targets Java 11)
- Android SDK, via `ANDROID_HOME` or `sdk.dir` in `local.properties`

## Building

```bash
./gradlew assembleRelease
```

## Testing

```bash
./gradlew testDebugUnitTest
```

Tests run on the JVM and use Ktor's `MockEngine` for HTTP; no device, emulator or network access is required.

## Code style

- Follow existing conventions in the codebase.
- Minimize non-test dependencies.
- Keep public API surface minimal. New public types and functions need a clear reason to exist.
- Never log or put the SDK key's secret in a message; use `SdkKey.publicPrefix`.
- All provider behavior must align with [providers.md](https://github.com/Dynatrace/feature-management-knowledge-base) (sections 1.2, 2.2, 2.3, 4.2, 5, 6 and 7).

## Releases

Releases are cut by [release-please](https://github.com/googleapis/release-please) from Conventional Commit
PR titles. The version lives in `version.txt` and is mirrored into the files listed in `release-please-config.json`.
