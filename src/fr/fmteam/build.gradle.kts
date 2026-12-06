import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FMTEAM"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "pizzareader"

    source {
        lang = "fr"
        baseUrl = "https://fmteam.fr"
        versionId = 2
    }
}
