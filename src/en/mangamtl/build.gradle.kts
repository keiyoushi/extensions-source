import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga MTL"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "manhuarm"

    source {
        lang = "en"
        baseUrl = "https://mtlmanga.org"
    }
}
