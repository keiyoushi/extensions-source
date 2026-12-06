import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jump Toon"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://jumptoon.com"
        lang = "ja"
    }
}
