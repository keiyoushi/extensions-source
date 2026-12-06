import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Raindrop Fansub"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "tr"
        baseUrl = "https://www.raindropteamfan.com"
    }
}
