import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LectorTMO (unoriginal)"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://lectortmo.vip"
    }

    deeplink {
        path("/manga/..*")
    }
}
