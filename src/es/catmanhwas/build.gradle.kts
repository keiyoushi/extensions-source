import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Catoons"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://cattoons.org"
    }

    deeplink {
        path("/series/..*")
    }
}
