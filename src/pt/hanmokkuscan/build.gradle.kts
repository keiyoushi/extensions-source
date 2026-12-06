import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hanmokku Scan"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zeistmanga"

    source {
        lang = "pt-BR"
        baseUrl = "https://hanmokkuscan.blogspot.com"
    }
}
