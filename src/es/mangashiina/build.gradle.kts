import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Mukai"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://mangamukai.com"
        id = 711368877221654433L
    }

    deeplink {
        path("/manga/..*")
    }
}
