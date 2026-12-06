import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaMee"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://manga-mee.jp"
    }
}
