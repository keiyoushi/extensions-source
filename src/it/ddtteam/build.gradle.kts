import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DDT Team"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "pizzareader"

    source {
        lang = "it"
        baseUrl = "https://ddt.hastateam.com"
    }
}
