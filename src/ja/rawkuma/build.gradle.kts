import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rawkuma"
    versionCode = 46
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://rawkuma.net"
        versionId = 2
    }

    deeplink {
        path("/series/..*")
        path("/manga/..*")
    }
}
