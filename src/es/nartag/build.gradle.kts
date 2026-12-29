import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rncalation"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://rncalation.online"
    }

    deeplink {
        path("/comics/..*")
    }
}
