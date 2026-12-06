import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KeroScans"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://keroscans.net"
        lang = "en"
    }
}
