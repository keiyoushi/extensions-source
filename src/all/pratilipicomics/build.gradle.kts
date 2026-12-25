import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

dependencies {
    testImplementation(libs.bundles.common)
    testImplementation(libs.junit)
}

keiyoushi {
    name = "Pratilipi Comics"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    listOf("hi", "en", "mr", "ta", "te", "gu", "bn", "kn", "ml").forEach { langCode ->
        source {
            lang = langCode
            baseUrl = "https://pratilipicomics.com"
        }
    }

    deeplink {
        path("/comic-series/..*")
    }
}

// Unit tests, not built in CI: ./gradlew :src:all:pratilipicomics:testDebugUnitTest
android {
    sourceSets.named("test") {
        kotlin.directories.add("test")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
