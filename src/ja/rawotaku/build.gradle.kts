import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Raw Otaku"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "mangareader"

    source {
        lang = "ja"
        baseUrl = "https://rawotaku.com"
    }
}
