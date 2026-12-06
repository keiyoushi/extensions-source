import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dilar"
    versionCode = 23
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://dilar.tube"
        versionId = 2
    }
}
