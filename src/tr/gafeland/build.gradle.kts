import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "gafeland"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "yomiko"

    source {
        lang = "tr"
        baseUrl = "https://gafeland.com"
    }
}
