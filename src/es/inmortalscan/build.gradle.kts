import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Inmortal Scan"
    versionCode = 5
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "es"
        baseUrl = "https://scan-inmortal.com"
    }
}
