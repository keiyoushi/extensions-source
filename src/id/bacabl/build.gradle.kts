import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

dependencies {
    testImplementation(libs.bundles.common)
    testImplementation(libs.junit)
}

keiyoushi {
    name = "BacaBl"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    libVersion = "1.6"

    source {
        baseUrl = "https://bacabl.net"
        lang = "id"
    }

    deeplink {
        path("/manga/..*")
    }
}

// Unit tests, not built in CI: ./gradlew :src:id:bacabl:testDebugUnitTest
android {
    sourceSets.named("test") {
        kotlin.directories.add("test")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
