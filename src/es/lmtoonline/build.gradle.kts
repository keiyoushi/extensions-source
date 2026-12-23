import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nanase Project"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://nanaseproject.com"
        id = 7732736838916328250L
    }

    deeplink {
        path("/manga/..*")
    }
}
