import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "oots"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        name = "The Order Of The Stick (OOTS)"
        lang = "en"
        baseUrl = "https://www.giantitp.com"
    }
}
