import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaRaw"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://mangaraw.co.uk"
        lang = "ja"
    }

    deeplink {
        path("/manga/..*")
    }
}
