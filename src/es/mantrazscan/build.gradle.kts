import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mantraz Scan"
    versionCode = 60
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://mantrazscanss.lat"
    }
}
