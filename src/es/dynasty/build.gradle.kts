import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dynasty"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://manhuako.net"
    }
}
