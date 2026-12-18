import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Outcats Scans"
    theme = "madara"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://outcatscans.net"
        lang = "tr"
    }
}
