import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Karh Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://karh.org"
    }

    source {
        lang = "en"
        baseUrl = "https://karh.org"
    }

    deeplink {
        path("/ar/..*")
        path("/en/..*")
    }
}
