import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Astral-Manga"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        name = "AstralManga"
        lang = "fr"
        baseUrl = "https://astral-manga.fr"
        versionId = 2
    }

    deeplink {
        path("/manga/..*")
    }
}
