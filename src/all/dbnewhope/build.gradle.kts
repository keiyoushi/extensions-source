import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DB New Hope"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "all"
        baseUrl = "https://dbnewhope.com"
    }
}
