import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Code Arc Mangas"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://mangas.codearctraducciones.com"
    }

    deeplink {
        path("/..*")
    }
}
