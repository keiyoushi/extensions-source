import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Alpha Manga"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://www.alpha-manga.com"
    }
}
