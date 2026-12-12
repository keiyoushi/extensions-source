import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Fropi"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://fropi.net"
        lang = "en"
    }

    deeplink {
        path("/series/..*")
    }
}
