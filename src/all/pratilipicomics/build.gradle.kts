import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pratilipi Comics"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    listOf("hi", "en", "mr", "ta", "te", "gu", "bn", "kn", "ml").forEach { langCode ->
        source {
            lang = langCode
            baseUrl = "https://pratilipicomics.com"
        }
    }

    deeplink {
        path("/comic-series/..*")
    }
}
