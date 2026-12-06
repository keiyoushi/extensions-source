import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaClub.net"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    listOf("en", "ko").forEach {
        source {
            lang = it
            baseUrl = "https://manhwaclub.net"
        }
    }
}
