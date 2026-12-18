import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Aniverse"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "fr"
        baseUrl = "https://aniverse.fr"
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
    }
}
