import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Panomic"
    versionCode = 11
    contentWarning = ContentWarning.MIXED
    theme = "koi"

    source {
        lang = "vi"
        baseUrl {
            custom("https://panomic.online")
        }
    }
}
