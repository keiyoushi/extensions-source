import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Culture Comics"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://comics.mw"
    }

    deeplink {
        path("/..*")
    }
}
