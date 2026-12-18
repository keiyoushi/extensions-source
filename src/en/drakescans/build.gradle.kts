import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Drake Scans"
    versionCode = 48
    contentWarning = ContentWarning.SAFE
    theme = "vinetheme"

    source {
        lang = "en"
        baseUrl = "https://drakecomic.net"
        versionId = 3
    }
}
