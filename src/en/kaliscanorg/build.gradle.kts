import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KaliScan.org (unoriginal)"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://kaliscan.org"
        lang = "en"
    }
}
