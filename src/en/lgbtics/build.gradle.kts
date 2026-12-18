import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lgbtics"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://lgbtics.com"
    }
}
