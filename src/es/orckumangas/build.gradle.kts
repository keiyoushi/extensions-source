import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OrckuMangas"
    versionCode = 6
    contentWarning = ContentWarning.NSFW

    source {
        name = "Orcku Mangas"
        lang = "es"
        baseUrl = "https://orckumangas.com"
    }

    deeplink {
        path("/ficha")
    }
}
