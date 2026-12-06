import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Slayer"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "fuzzydoodle"

    source {
        name = "هنتاي سلاير"
        lang = "ar"
        baseUrl = "https://hentaislayer.net"
    }
}
