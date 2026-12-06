import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Niceoppai"
    versionCode = 32
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://www.niceoppai.net"
    }
}
