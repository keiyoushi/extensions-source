import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LeerMangaEsp"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://mangalect.org"
    }

    deeplink {
        host("mangalect.org")
        path("/manga/..*")
        path("/leer-m/..*")
    }
}
