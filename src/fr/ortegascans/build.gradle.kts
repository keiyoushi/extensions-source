import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ortega Scans"
    versionCode = 6
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://ortegascans.fr"
    }
}
