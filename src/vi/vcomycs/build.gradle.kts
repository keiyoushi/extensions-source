import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ViViComi"
    theme = "vivicomi"
    versionCode = 7
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://vivicomi21.info")
        }
        // Kept from "Vcomycs"
        id = 5613705645187939531L
    }
}
