import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komiku.com"
    versionCode = 38
    contentWarning = ContentWarning.SAFE

    source {
        lang = "id"
        baseUrl = "https://01.komiku.asia"
    }
}
