import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KomikDex"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://komikdex.net"
    }

    deeplink {
        path("/manga/..*")
    }
}
