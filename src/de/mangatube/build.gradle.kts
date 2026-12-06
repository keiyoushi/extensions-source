import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Tube"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "de"
        baseUrl = "https://manga-tube.me"
    }
}
