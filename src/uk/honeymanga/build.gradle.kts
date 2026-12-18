import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HoneyManga"
    versionCode = 13
    contentWarning = ContentWarning.MIXED

    source {
        lang = "uk"
        baseUrl = "https://honey-manga.com.ua"
    }

    deeplink {
        path("/book/..*")
    }
}
