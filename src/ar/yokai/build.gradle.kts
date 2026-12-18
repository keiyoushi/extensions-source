import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yokai"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "ar"
        baseUrl = "https://yokai-team.blogspot.com"
    }
}
