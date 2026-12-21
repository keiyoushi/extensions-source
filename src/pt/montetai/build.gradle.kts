import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Monte Tai"
    versionCode = 71
    contentWarning = ContentWarning.SAFE

    source {
        lang = "pt-BR"
        baseUrl = "https://montetaiscanlator.xyz"
    }

    deeplink {
        path("/obra/..*")
        path("/manga/..*")
    }
}
