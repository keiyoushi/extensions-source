import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hikarinagi"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh"
        baseUrl = "https://www.hikarinagi.org"
    }
}
