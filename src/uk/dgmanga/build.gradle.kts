import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DGManga"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "uk"
        baseUrl = "https://dgmanga.app"
        versionId = 2
    }

    deeplink {
        path("/title/..*")
    }
}
