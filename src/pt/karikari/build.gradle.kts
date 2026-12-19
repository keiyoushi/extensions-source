import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KariKari"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://karikari.app"
    }

    deeplink {
        path("/obra/..*")
        path("/ler/..*")
    }
}
