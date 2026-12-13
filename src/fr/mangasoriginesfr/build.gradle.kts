import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangas Kaï"
    versionCode = 63
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://mangaskai.com"
        id = 4803238581797687746L
    }

    deeplink {
        host("mangaskai.com")
        host("www.mangaskai.com")
        path("/manga/..*")
    }
}
