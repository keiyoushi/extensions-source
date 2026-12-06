import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

dependencies {
    testImplementation(libs.bundles.common)
    testImplementation(libs.junit)
}

keiyoushi {
    name = "Asura Scans"
    versionCode = 73
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

    source {
        lang = "en"
        baseUrl = "https://asurascans.com"
    }

    deeplink {
        path("/comics/..*")
    }
}

// Unit tests, not built in CI: ./gradlew :src:en:asurascans:testDebugUnitTest
android {
    sourceSets.named("test") {
        kotlin.directories.add("test")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
