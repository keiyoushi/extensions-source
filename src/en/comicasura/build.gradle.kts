import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Asura"
    versionCode = 5
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "en"
        baseUrl = "https://comicasura.net"
    }
}
