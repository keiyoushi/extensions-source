import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Opiatoon"
    versionCode = 5
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://opiatoon.shop"
    }
}
