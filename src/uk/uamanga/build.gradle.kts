import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "UAManga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "uk"
        baseUrl = "https://uamanga.com"
    }

    deeplink {
        path("/title/..*")
    }
}
