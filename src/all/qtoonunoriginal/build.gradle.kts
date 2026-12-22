import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Qtoon (unoriginal)"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    listOf("en", "es", "fr", "pt-BR").forEach { language ->
        source {
            lang = language
            baseUrl = "https://qtoon.org"
        }
    }

    deeplink {
        path("/manga/..*")
        path("/manhwa/..*")
        path("/manhua/..*")
        path("/novel/..*")
        path("/comic/..*")
        path("/one_shot/..*")
        path("/read/..*")
    }
}
