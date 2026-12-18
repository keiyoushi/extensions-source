import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Paradise BL"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "ar"
        baseUrl = "https://paradise-bl.com"
    }
}
