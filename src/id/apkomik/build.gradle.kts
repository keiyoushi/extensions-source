import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "APKOMIK"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl {
            custom("https://01.apkomik.com")
        }
    }
}
