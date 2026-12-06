import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Arthur Scan"
    versionCode = 8
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://arthurscan.xyz"
    }
}
