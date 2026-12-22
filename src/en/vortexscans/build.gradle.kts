import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Vortex Scans"
    pkgName = "en.arvenscans"
    versionCode = 63
    contentWarning = ContentWarning.SAFE
    theme = "iken"

    source {
        baseUrl = "https://vortexscans.org"
        lang = "en"
    }
}
