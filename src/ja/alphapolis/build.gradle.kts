import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Alphapolis"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://www.alphapolis.co.jp"
        versionId = 2
    }
}
