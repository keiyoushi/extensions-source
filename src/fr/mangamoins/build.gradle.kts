import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaMoins"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://mangamoins.com"
    }
}
