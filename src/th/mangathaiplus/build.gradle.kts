import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaThaiPlus"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://mangathaiplus.com"
    }

    deeplink {
        path("/series/..*")
    }
}
