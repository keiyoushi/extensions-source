import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaForFree.net"
    versionCode = 3
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    listOf("en", "ko", "all").forEach {
        source {
            lang = it
            baseUrl = "https://mangaforfree.net"
        }
    }
}
