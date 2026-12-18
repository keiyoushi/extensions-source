import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FapManga"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl = "https://fapmanga.com"
    }

    deeplink {
        path("/truyen-hentai/..*")
    }
}
