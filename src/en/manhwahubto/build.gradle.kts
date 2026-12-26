import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaHub.to"
    theme = "madara"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://manhwahub.to"
        lang = "en"
    }
}
