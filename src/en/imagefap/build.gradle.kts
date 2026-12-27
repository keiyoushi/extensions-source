import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ImageFap"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    source {
        name = "ImageFap"
        lang = "en"
        baseUrl = "https://imagefap.com"
    }
}
