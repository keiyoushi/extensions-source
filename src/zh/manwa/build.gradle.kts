import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manwa"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        name = "漫蛙"
        lang = "zh"
        baseUrl = "https://manwa.me"
    }
}
