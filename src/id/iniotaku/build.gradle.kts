import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "IniOtaku"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zeistmanga"

    source {
        lang = "id"
        baseUrl = "https://www.iniotaku2.com"
    }
}
