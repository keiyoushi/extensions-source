import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga1000"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://hachiraw.win"
        versionId = 2
    }
}
