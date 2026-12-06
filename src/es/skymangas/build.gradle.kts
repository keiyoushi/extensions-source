import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SkyMangas"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://skymangas.com"
        versionId = 2
    }

    deeplink {
        path("/manhua/..*")
        path("/leer/..*")
        path("/autores/..*")
        path("/artistas/..*")
        path("/generos/..*")
        path("/genero/..*")
        path("/tags/..*")
    }
}
