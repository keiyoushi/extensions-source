import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OreManga"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://www.oremanga.net"
    }
}
