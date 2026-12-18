import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga-Bay"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://manga-bay.biz"
    }

    deeplink {
        host("manga-bay.biz")
        host("read.manga-bay.org")
        path("/..*-..*\\.html")
    }
}
