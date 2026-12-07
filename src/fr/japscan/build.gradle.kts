import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Japscan"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://www.japscan.foo"
        id = 11L
    }
}
