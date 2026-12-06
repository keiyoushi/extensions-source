import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Flix"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        name = "MangaFlix"
        lang = "pt-BR"
        baseUrl = "https://mangaflix.net"
    }
}
