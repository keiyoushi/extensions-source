import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Shinobi Scans"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://shinobiscans.com"
        lang = "it"
    }
}
