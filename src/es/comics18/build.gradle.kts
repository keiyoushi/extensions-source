import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comics18"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://comics18.org"
    }

    deeplink {
        path("/..*")
    }
}
