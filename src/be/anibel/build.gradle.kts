import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Anibel"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "be"
        baseUrl = "https://anibel.net"
    }

    deeplink {
        path("/manga/..*")
    }
}
