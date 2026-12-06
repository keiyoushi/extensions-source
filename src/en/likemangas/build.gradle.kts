import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LikeMangas"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        baseUrl = "https://likemangas.org"
        lang = "en"
    }

    deeplink {
        path("/comic/..*")
    }
}

dependencies {
    testImplementation(libs.bundles.common)
    testImplementation(libs.junit)
    testImplementation("io.mockk:mockk:1.13.13")
}

// Unit tests, not built in CI: ./gradlew :src:en:likemangas:testDebugUnitTest
android {
    sourceSets.named("test") {
        kotlin.directories.add("test")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
