import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Kulesi"
    theme = "uzaymanga"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://mangakulesi.com"
        lang = "tr"
    }
}
