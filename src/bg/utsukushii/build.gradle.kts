import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Utsukushii"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "mmrcms"

    source {
        lang = "bg"
        baseUrl = "https://utsukushii-bg.com"
    }
}
