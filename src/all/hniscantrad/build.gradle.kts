import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HNI-Scantrad"
    versionCode = 5
    contentWarning = ContentWarning.SAFE
    theme = "pizzareader"

    source {
        lang = "all"
        baseUrl = "https://hni-scantrad.net"
    }
}
