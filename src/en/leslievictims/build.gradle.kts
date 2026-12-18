import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Leslie&Victims"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://leslie-victims.pages.dev"
    }
}
