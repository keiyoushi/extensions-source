import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "InkStory"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "inkstory"

    source {
        lang = "ru"
        baseUrl = "https://inkstory.net"
        versionId = 2
    }
}
