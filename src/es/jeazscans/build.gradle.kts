import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jeaz Scans"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://lectorhub.j5z.xyz"
        versionId = 2
    }
}
