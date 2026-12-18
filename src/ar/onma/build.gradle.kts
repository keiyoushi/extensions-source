import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Onma"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "mmrcms"

    source {
        name = "مانجا اون لاين"
        lang = "ar"
        baseUrl = "https://www.onma.me"
    }
}
