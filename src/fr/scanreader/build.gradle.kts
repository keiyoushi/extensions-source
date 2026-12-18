import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Scan Reader"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "scanreader"

    source {
        lang = "fr"
        baseUrl = "https://scanreader.net"
    }
}
