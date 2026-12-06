import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OreManga"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "zmanga"

    source {
        lang = "th"
        baseUrl = "https://www.oremanga.net"
    }
}
