import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RoManga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "ro"
        baseUrl = "https://reader.romanga.ro"
    }
}
