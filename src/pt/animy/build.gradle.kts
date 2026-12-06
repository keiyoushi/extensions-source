import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Animy"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://animy.net"
        lang = "pt-BR"
    }

    deeplink {
        path("/manga/..*")
    }
}
