import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TuiTruyen"
    versionCode = 7
    contentWarning = ContentWarning.SAFE
    theme = "bfang"

    source {
        lang = "vi"
        baseUrl {
            custom("https://tuitruyen.top")
        }
    }
}
