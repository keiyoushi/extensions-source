import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhuanext"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://manhuanext.com"
    }
}
