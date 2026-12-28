import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "XoManga"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://www.xomanga.site"
    }

    deeplink {
        path("/details")
        path("/details.html")
        path("/reader")
        path("/reader.html")
    }
}
