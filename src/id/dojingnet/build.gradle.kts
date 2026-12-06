import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dojing.net"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl = "https://dojing.net"
    }
}
