import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KunManga.co.uk"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zinmangaart"

    source {
        baseUrl = "https://www.kunmanga.co.uk"
        lang = "en"
    }
}
