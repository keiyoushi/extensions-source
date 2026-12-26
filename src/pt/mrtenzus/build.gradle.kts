import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MR Tenzus"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://mrtenzus.com"
    }
}
