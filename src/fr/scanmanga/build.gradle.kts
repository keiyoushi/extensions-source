import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Scan-Manga"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://m.scan-manga.com"
        lang = "fr"
    }

    deeplink {
        host("m.scan-manga.com")
        host("www.scan-manga.com")
        path("/..*/..*\\.html")
    }
}
