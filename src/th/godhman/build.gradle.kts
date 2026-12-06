import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "GodhMan"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://www.godhman.net"
        lang = "th"
    }
}
