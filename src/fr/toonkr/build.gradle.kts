import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toonkr"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://toonkr.org"
    }

    deeplink {
        path("/manhwa/..*")
        path("/lire/..*")
    }
}
