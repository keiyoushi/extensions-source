import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Beltoon"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "balcony"

    source {
        lang = "ja"
        baseUrl = "https://www.beltoon.jp"
    }
}
