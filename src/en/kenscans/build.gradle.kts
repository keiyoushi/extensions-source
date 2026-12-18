import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ken Scans"
    theme = "renascans"
    versionCode = 39
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://kencomics.com"
        lang = "en"
    }
}
