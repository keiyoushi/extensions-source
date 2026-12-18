import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jelly Comics"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "vi"
        baseUrl = "https://jellycomics.online"
    }
}
