import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ainz Scans"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "loneseal"

    source {
        lang = "id"
        id = 6828652413569586396
        baseUrl {
            custom("https://v1.ainzscans.uk")
        }
    }
}
