import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RawDEX"
    versionCode = 57
    contentWarning = ContentWarning.NSFW

    source {
        lang = "ko"
        baseUrl = "https://rawdex.net"
    }
}
