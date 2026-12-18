import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "gafeland"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://gafeland.com"
    }
}
