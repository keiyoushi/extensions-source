import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hwago"
    versionCode = 57
    contentWarning = ContentWarning.MIXED
    theme = "hwalumi"

    source {
        lang = "id"
        baseUrl = "https://01.hwago.com"
    }
}
