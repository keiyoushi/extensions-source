import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AR Hentai"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        name = "آر هنتاي"
        lang = "ar"
        baseUrl = "https://arhentai.net"
    }
}
