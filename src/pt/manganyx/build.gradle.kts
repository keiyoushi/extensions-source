import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga NXY"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "aurora"

    source {
        lang = "pt-BR"
        baseUrl = "https://manganyx.com"
    }
}
