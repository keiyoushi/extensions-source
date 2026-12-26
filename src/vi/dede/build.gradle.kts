import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DeDe"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://www.dede.city")
        }
    }

    deeplink {
        path("/story/..*")
        path("/cosplay/..*")
    }
}
