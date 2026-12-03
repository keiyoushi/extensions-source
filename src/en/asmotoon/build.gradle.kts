import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Asmodeus Scans"
    versionCode = 7
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"
    theme = "keyoapp"

    source {
        lang = "en"
        baseUrl = "https://asmotoon.com"
        versionId = 2
    }

    deeplink {
        path("/..*")
    }
}
