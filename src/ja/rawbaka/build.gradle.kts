import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RawBaka"
    versionCode = 58
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://rawbaka.site"
    }

    deeplink {
        path("/manga/..*")
    }
}
