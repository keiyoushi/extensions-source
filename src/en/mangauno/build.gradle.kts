import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga.uno"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://manga.uno"
    }

    deeplink {
        path("/m/..*")
        path("/r/..*")
    }
}
