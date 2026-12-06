import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Flame Comics"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://flamecomics.xyz"
        id = 8531542650987673943L
    }
}
