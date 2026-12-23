import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiUkr"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "uk"
        baseUrl = "https://hentaiukr.com"
    }

    deeplink {
        path("/manga/..*")
        path("/korean/..*")
    }
}
