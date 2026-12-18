import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Baozinho"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://baozinho.com"
        lang = "pt-BR"
    }

    deeplink {
        path("/obras/..*")
    }
}
