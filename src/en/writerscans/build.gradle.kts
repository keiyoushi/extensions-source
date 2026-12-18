import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Writer Scans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "keyoapp"

    source {
        lang = "en"
        baseUrl = "https://writerscans.com"
    }
}
