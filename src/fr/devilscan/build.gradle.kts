import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Devil Scan"
    pkgName = "fr.rimuscans"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://devilscan.com"
        id = 203984087587807085L
    }
}
