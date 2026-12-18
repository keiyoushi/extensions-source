import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaOnline.fun"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "mangahub"

    source {
        lang = "en"
        baseUrl = "https://mangaonline.fun"
    }
}
