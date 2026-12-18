import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai.yoga"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://hentai.yoga"
    }

    deeplink {
        path("/manhwa/..*")
        path("/manga/..*")
    }
}
