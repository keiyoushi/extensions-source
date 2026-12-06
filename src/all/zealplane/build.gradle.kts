import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ZealPlane"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "all"
        baseUrl = "https://www.zealplane.com"
    }

    deeplink {
        path("/details/..*")
    }
}

dependencies {
    testImplementation(libs.bundles.common)
    testImplementation(libs.junit)
}

// Unit tests, not built in CI: ./gradlew :src:all:zealplane:testDebugUnitTest
android {
    sourceSets.named("test") {
        kotlin.directories.add("test")
        resources.directories.add("test/resources")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
