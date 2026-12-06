import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nami Comic"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "comiciviewer"

    source {
        lang = "ja"
        baseUrl = "https://namicomic.jp"
    }
}
