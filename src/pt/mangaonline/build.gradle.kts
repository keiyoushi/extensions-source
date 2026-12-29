import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Online"
    versionCode = 60
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://mangabr.blog"
        versionId = 3
    }

    deeplink {
        path("/manga/..*")
        path("/capitulo/..*")
        path("/genre/..*")
    }
}
