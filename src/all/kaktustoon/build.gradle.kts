import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kaktustoon"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    listOf("es", "pt-BR", "tr").forEach {
        source {
            lang = it
            baseUrl = "https://kaktustoon.com"
        }
    }

    deeplink {
        path("/anime/..*")
        path("/es/anime/..*")
        path("/pt/anime/..*")
    }
}
