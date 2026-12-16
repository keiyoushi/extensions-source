import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Crab"
    versionCode = 28
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://es.mangacrab.org"
    }

    deeplink {
        host("es.mangacrab.org")
        host("mangacrab.org")
        path("/series/..*")
    }
}
