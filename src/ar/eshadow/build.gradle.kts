import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EShadow"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://shadowss.net"
        lang = "ar"
    }
}
