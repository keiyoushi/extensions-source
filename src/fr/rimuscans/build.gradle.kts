import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rimu Scans"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://rimucomics.com"
    }
}
