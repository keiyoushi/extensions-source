import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rolia Scan"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "mangataro"

    source {
        lang = "en"
        baseUrl = "https://roliascan.com"
    }
}
