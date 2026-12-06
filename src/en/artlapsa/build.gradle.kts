import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Art Lapsa"
    versionCode = 9
    contentWarning = ContentWarning.MIXED
    theme = "keyoapp"

    source {
        lang = "en"
        baseUrl = "https://artlapsa.com"
    }
}
