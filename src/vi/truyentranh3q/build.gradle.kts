import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenTranh3Q"
    theme = "fastscan"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl = "https://truyentranh3q.org"
    }
}
