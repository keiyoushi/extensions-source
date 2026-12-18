import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comirela"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "comiciviewer"

    source {
        lang = "ja"
        baseUrl = "https://comirela.com"
    }
}
