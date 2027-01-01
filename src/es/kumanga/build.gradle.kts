import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kumanga"
    versionCode = 12
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://www.kumanga.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
