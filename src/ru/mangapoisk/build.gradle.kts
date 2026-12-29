import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaPoisk"
    versionCode = 19
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ru"
        baseUrl {
            custom("https://mangapoisk.dev")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
