import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaYi"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://mangayi.com"
    }
}
