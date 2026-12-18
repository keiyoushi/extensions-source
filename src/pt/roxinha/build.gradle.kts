import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Roxinha"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://roxinha.online"
    }

    deeplink {
        path("/manga/..*")
    }
}
