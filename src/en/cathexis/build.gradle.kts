import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Cathexis"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://www.cathexis.world"
        lang = "en"
    }

    deeplink {
        path("/..*")
    }
}
