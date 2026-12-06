import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "VisorManga (unoriginal)"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://visormanga.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
