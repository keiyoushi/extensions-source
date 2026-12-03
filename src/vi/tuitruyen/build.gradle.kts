import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TuiTruyen"
    versionCode = 7
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"
    theme = "bfang"

    source {
        lang = "vi"
        baseUrl {
            custom("https://tuitruyen.top")
        }
    }
}
