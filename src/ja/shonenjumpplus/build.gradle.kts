import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Shonen Jump+"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "gigaviewer"

    source {
        lang = "ja"
        baseUrl = "https://shonenjumpplus.com"
    }
}
