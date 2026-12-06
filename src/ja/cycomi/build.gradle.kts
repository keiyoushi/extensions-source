import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CyComi"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://cycomi.com"
    }
}
