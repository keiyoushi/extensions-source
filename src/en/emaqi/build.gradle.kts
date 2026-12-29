import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "emaqi"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://emaqi.com"
    }

    deeplink {
        path("/manga/..*")
        path("/reader/..*")
    }
}
