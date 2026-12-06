import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaPoisk"
    versionCode = 18
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ru"
        baseUrl {
            custom("https://mangapoisk.me")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
