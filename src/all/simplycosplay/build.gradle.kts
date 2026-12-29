import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Simply Cosplay"
    versionCode = 5
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://www.simply-cosplay.com"
    }

    deeplink {
        host("www.simply-cosplay.com")
        host("simply-cosplay.com")
        path("/sets/..*")
        path("/series/..*")
        path("/characters/..*")
        path("/personas/..*")
        path("/tags/..*")
    }
}
