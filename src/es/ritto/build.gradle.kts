import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ritto"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://ritto.cc"
    }

    deeplink {
        path("/obra/..*")
        path("/scan/..*")
        path("/autor/..*")
        path("/catalogo")
    }
}
