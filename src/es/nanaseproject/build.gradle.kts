import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nanase Project"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://nanaseproject.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
