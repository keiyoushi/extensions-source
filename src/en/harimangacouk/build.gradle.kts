import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HariManga.co.uk"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zinmangaart"

    source {
        baseUrl = "https://www.harimanga.co.uk"
        lang = "en"
    }
}
