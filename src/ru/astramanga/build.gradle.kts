import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AstraManga"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ru"
        baseUrl = "https://astramanga.org"
    }

    deeplink {
        path("/manga/..*")
    }
}
