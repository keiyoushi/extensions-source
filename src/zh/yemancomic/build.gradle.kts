import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

dependencies {
    testImplementation(libs.bundles.common)
    testImplementation(libs.junit)
}

keiyoushi {
    name = "Yemancomic"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        name = "Yemancomic"
        baseUrl = "https://yemancomic.com"
        lang = "zh"
    }

    deeplink {
        path("/book/..*")
        path("/books/..*")
        path("/chapter/..*")
    }
}

// Unit tests, not built in CI: ./gradlew :src:zh:yemancomic:testDebugUnitTest
android {
    sourceSets.named("test") {
        kotlin.directories.add("test")
        resources.srcDir("test-resources")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
