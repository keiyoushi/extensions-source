import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hiveworks Comics"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://hiveworkscomics.com"
    }
}

// The @Source processor only applies to the main source set.
tasks.matching { it.name.startsWith("ksp") && it.name.contains("UnitTest") }.configureEach {
    enabled = false
}
