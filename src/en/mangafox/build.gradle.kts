import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaFox"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://fanfox.net"
    }
}
