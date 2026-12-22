import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EchoManga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://echomanga.net"
    }
}
