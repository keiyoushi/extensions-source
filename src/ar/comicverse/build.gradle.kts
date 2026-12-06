import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Verse"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "ar"
        baseUrl = "https://arcomixverse.blogspot.com"
    }
}
