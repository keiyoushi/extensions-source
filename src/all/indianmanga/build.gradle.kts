import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "IndianManga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://indianmanga.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
