import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Crunchyroll Manga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://www.crunchyroll.com"
    }

    deeplink {
        path("/manga/title/..*")
        path("/manga/reader/..*")
    }
}
