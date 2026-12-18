import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RitharScans"
    versionCode = 7
    contentWarning = ContentWarning.SAFE
    theme = "keyoapp"

    source {
        lang = "en"
        baseUrl = "https://ritharscans.com"
    }
}
