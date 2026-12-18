import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EShadow"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://eshadow.net"
        lang = "ar"
    }
}
