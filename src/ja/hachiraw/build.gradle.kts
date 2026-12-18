import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hachiraw"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://hachiraw.net"
    }

    deeplink {
        host("hachiraw.net")
        path("/manga/..*")
    }
}
