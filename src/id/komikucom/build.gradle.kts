import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komiku.com"
    versionCode = 39
    contentWarning = ContentWarning.SAFE

    source {
        lang = "id"
        baseUrl = "https://02.komiku.asia"
    }
}
