import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AnimeSama"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://anime-sama.tv"
    }

    deeplink {
        path("/catalogue/..*")
    }
}
