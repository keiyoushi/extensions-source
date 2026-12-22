import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lmtos"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://lmtos.net"
    }
}
