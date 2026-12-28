import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kumanga"
    versionCode = 11
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://www.kumanga.com"
    }

    deeplink {
        path("/manga/..*")
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
