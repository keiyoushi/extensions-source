import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nortverse"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://nortverse.com"
        lang = "en"
    }

    deeplink {
        path("/comic/..*")
    }
}
