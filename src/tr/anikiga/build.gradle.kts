import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Anikiga"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://anikiga.com"
    }
}
