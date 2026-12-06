import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AnimeSama"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://anime-sama.to"
    }

    deeplink {
        host("anime-sama.to")
        path("/catalogue/..*")
    }
}
