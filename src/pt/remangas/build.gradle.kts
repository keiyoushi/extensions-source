import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "WiComix"
    versionCode = 59
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://loobyt.org"
        id = 7462657023971681136
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
        path("/ler/..*")
    }
}
