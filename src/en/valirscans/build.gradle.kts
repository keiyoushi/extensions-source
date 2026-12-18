import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Valir Scans"
    versionCode = 22
    contentWarning = ContentWarning.SAFE
    theme = "vinetheme"

    source {
        lang = "en"
        baseUrl = "https://valirscans.org"
        versionId = 4
    }
}
