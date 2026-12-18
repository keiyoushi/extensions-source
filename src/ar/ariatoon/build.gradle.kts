import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AriaToon"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://ariatoon.com"
    }
}
