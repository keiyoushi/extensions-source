import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Quadrinhos de Sexo"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://www.quadrinhosdesexo.com"
        lang = "pt-BR"
    }

    deeplink {
        path("/..*")
    }
}
