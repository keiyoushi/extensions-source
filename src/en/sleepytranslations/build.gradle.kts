import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sleepy Translations"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://sleepytranslations.com"
    }
}
