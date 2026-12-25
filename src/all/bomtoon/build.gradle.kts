import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bomtoon"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "balcony"

    source {
        lang = "ko"
        baseUrl = "https://www.bomtoon.com"
    }

    source {
        lang = "zh"
        baseUrl = "https://www.bomtoon.tw"
    }
}
