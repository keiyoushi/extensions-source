import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kodansha"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://kodansha.us"
        versionId = 2
    }
}
