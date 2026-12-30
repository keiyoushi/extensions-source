import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sokuyomi"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://sokuyomi.jp"
    }
}
