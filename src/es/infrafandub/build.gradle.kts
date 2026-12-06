import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "InfraFandub"
    versionCode = 4
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "es"
        baseUrl = "https://infrafandub.com"
    }
}
