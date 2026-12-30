import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LectorManga.lat"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://lector-mangas.lat"
        versionId = 2
    }
}
