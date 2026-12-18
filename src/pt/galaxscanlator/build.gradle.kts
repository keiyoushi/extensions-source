import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "GALAX Scans"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    theme = "zeistmanga"

    source {
        lang = "pt-BR"
        baseUrl = "https://galaxscanlator.blogspot.com"
    }
}
