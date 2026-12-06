import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mecha Comic"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://mechacomic.jp"
        lang = "ja"
    }
}
