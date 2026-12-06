import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hayalistic"
    versionCode = 6
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://hayalistic.online"
    }
}
