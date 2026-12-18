import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Gibiverso"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://gibiverso.com"
        lang = "pt-BR"
    }

    deeplink {
        path("/serie/..*")
        path("/edicao/..*")
        path("/app/serie/..*")
        path("/app/edicao/..*")
        path("/app/ler/..*")
    }
}
