import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhuarm"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "manhuarm"

    listOf("ar", "en", "es", "fr", "id", "it", "pt-BR").forEach {
        source {
            lang = it
            baseUrl = "https://manhuarmtl.com"
        }
    }
}
