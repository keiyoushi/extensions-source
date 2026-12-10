import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rutoki"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://rutoki.com"
        lang = "ru"
    }

    deeplink {
        path("/manga/..*")
    }
}
