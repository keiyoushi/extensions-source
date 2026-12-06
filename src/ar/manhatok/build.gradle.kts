import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhatok"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "ar"
        baseUrl = "https://manhatok.blogspot.com"
    }
}
