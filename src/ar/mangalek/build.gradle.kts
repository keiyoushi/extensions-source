import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangalek"
    versionCode = 15
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        name = "مانجا ليك"
        lang = "ar"
        baseUrl {
            mirrors(
                "https://mangaleknet.com",
                "https://lekmanga.online",
                "https://like-manga.net",
                "https://lekmanga.site",
                "https://manga-leko.site",
            )
        }
    }
}
