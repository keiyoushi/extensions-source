import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaSuper"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://mangasuper.com"
    }
}
