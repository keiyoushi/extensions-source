import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Inkapk"
    versionCode = 4
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://inka.noveltraduz.com"
    }
}
