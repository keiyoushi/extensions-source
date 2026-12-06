import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KazeScans"
    theme = "zeistmanga"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://www.kazescans.com"
        lang = "tr"
    }
}
