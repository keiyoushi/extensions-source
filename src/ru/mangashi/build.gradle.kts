import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga-shi"
    versionCode = 53
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ru"
        baseUrl = "https://manga-shi.org"
    }

    deeplink {
        path("/manga/..*")
    }
}
