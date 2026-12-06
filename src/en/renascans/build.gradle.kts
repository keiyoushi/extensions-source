import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Renascans"
    theme = "renascans"
    versionCode = 30
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://renascans.net"
        lang = "en"
    }
}
