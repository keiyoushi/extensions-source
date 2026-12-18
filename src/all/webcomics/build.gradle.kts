import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Webcomics"
    versionCode = 14
    contentWarning = ContentWarning.SAFE

    listOf("en", "fr", "pt", "es", "id").forEach {
        source {
            lang = it
            baseUrl = "https://webcomicsapp.com"
            versionId = 2
        }

        deeplink {
            path("/$it/..*/..*/..*")
        }
    }
}
