import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komiwa"
    versionCode = 8
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://www.komiwa.net"
    }

    deeplink {
        host("www.komiwa.net")
        host("komiwa.net")
        path("/manga/..*")
        path("/chapter/..*")
        path("/genero/..*")
        path("/tipo/..*")
        path("/demografia/..*")
    }
}
