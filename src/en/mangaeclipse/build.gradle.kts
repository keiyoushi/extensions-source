import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Eclipse"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://mangaeclipse.com"
        lang = "en"
    }
}
