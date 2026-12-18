import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "JComic"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        lang = "zh"
        baseUrl = "https://jcomic.net"
    }
}
