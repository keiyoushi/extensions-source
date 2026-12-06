import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FOD"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://manga.fod.fujitv.co.jp"
    }
}
