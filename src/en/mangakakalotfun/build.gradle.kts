import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangakakalot.fun"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "mangahub"

    source {
        lang = "en"
        baseUrl = "https://mangakakalot.fun"
    }
}
