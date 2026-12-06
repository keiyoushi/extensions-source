import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tsundoku Traduções"
    versionCode = 11
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "pt-BR"
        baseUrl = "https://tsundoku.com.br"
    }
}
