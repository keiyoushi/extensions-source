import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Stop"
    versionCode = 14
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://mangastop.net"
    }

    deeplink {
        path("/obra/..*")
        path("/leitor/..*")
        path("/manga/..*")
    }
}
