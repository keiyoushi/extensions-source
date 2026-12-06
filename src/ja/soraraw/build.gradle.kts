import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SoraRaw"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://soraraw.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
