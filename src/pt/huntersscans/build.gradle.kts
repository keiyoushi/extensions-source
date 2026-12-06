import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hunters Scans"
    versionCode = 12
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        name = "Hunters Scan"
        lang = "pt-BR"
        baseUrl = "https://readhunters.xyz"
    }
}
