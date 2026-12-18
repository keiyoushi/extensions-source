import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kemono"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "kemono"

    source {
        lang = "all"
        baseUrl = "https://kemono.cr"
    }
}
