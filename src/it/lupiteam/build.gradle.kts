import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LupiTeam"
    versionCode = 3
    contentWarning = ContentWarning.SAFE
    theme = "pizzareader"

    source {
        lang = "it"
        baseUrl = "https://lupiteam.net"
        versionId = 2
    }
}
