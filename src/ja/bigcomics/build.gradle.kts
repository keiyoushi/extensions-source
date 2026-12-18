import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Big Comics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "comiciviewer"

    source {
        lang = "ja"
        baseUrl = "https://bigcomics.jp"
    }
}
