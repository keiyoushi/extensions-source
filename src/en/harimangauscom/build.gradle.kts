import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HariManga.us.com"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zinmangaart"

    source {
        baseUrl = "https://www.harimanga.us.com"
        lang = "en"
    }
}
