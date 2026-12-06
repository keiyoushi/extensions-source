import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ichijou Translations"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://ichijoutranslations.com"
        lang = "es"
    }

    deeplink {
        path("/obras/..*")
    }
}
