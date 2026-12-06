import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ReiManga"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://reimanga.net"
    }

    deeplink {
        path("/manga/..*")
    }
}
