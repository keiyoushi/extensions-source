import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ainz Scans ID"
    versionCode = 1
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "loneseal"

    source {
        lang = "id"
        baseUrl = "https://v1.ainzscans.uk"
        baseUrl {
            custom("https://v1.ainzscans.uk")
        }
    }
}
