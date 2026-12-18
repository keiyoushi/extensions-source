import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nyanu Kafe"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "keyoapp"

    source {
        lang = "en"
        baseUrl = "https://nyanukafe.com"
    }
}
