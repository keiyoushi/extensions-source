import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ameba Manga"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://dokusho-ojikan.jp"
    }
}
