import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nuvia Toon"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://nuviatoon.org"
    }

    deeplink {
        path("/comics/..*")
    }
}
