import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LectorTmo.online (unoriginal)"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://lectortmo.online"
    }

    deeplink {
        path("/..*")
    }
}
