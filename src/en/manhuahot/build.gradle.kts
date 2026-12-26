import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhuaHot"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://manhuahot.com"
    }
}
