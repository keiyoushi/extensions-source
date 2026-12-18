import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ainz Scans ID"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "loneseal"

    source {
        lang = "id"
        baseUrl = "https://v3.ainzscans01.com"
    }
}
