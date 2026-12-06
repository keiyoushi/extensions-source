import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Niji Translations"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://niji-translations.com"
        lang = "ar"
    }
}
