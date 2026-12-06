import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiClap"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "galleryadults"

    listOf("en", "ja", "es", "fr", "ko", "de", "ru", "all").forEach { language ->
        source {
            lang = language
            baseUrl = "https://hentaiclap.com"
        }
    }

    deeplink {
        path("/read/..*")
    }
}
