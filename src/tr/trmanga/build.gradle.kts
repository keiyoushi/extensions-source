import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tr Manga"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    deeplink {
        path("/webtoon/..*")
    }

    source {
        name = "TrManga"
        lang = "tr"
        baseUrl = "https://trmanga.com"
    }
}
