import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Grabber Zone"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "all"
        baseUrl = "https://grabber.zone"
    }
}
