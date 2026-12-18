import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "eBookJapan"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://ebookjapan.yahoo.co.jp"
    }
}
