import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaTaro"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "mangataro"

    listOf("en", "pt-BR", "it").forEach { language ->
        source {
            lang = language
            baseUrl = "https://mangataro.org"
        }
    }
}
