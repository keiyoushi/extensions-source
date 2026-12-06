import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Vinne Veritas - CCC"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    listOf("en", "es").forEach {
        source {
            name = "Vinnie Veritas - CCC"
            lang = it
            baseUrl = "https://ccc.vinnieveritas.com"
        }
    }
}
