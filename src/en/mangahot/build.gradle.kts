import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaFast"
    versionCode = 71
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://mangafast.to"
        id = 1536742225206613908L
    }

    deeplink {
        path("/manga/..*")
    }
}
