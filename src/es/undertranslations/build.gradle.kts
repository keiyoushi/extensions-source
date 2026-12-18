import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "UnderTranslations"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://undertranslations.com"
        lang = "es"
    }
}
