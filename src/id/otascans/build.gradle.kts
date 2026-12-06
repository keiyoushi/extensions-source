import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ota Scans"
    versionCode = 5
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "id"
        baseUrl = "https://yurilab.top"
    }
}
