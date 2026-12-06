import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Goda"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "goda"

    source {
        lang = "en"
        baseUrl = "https://manhuascans.org"
    }
}
