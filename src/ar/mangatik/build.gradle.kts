import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaTik"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://mangatik.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
