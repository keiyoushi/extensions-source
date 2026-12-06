import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sushi-Scan"
    versionCode = 19
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "fr"
        baseUrl = "https://sushiscan.net"
    }
}
