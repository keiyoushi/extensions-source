import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MAGCOMI"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "gigaviewer"

    source {
        lang = "ja"
        baseUrl = "https://magcomi.com"
    }
}
