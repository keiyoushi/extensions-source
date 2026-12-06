import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nyx Scans"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "iken"

    source {
        baseUrl = "https://nyxscans.com"
        lang = "en"
    }
}
