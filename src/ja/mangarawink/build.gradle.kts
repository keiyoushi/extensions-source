import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangaraw.ink"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl {
            custom("https://mangaraw.ink")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
