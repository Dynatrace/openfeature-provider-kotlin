plugins {
    id("com.android.library") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.2.10"
}

group = "com.dynatrace.openfeature"
version = "0.0.0"

android {
    namespace = "com.dynatrace.openfeature"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        // android.util.Log is a stub in JVM unit tests
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        explicitApi()
    }
}

dependencies {
    api("dev.openfeature:kotlin-sdk:0.8.0")
    api("io.ktor:ktor-client-core:3.1.3")
    implementation("dev.openfeature.kotlin.contrib.providers:ofrep-android:0.2.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("org.jetbrains.kotlin:kotlin-test:2.2.10")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("io.ktor:ktor-client-mock:3.1.3")
}

// ofrep-android 0.2.2 ships Java 22 bytecode (D8 handles it), so JVM unit tests need JDK 22+
tasks.withType<Test>().configureEach {
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(24)) })
}
