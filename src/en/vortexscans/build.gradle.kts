import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Vortex Scans"
    pkgName = "en.arvenscans"
    versionCode = 62
    contentWarning = ContentWarning.SAFE
    theme = "iken"

    source {
        baseUrl = "https://vortexscans.org"
        lang = "en"
    }
}
