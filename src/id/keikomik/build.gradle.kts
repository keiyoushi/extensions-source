import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Keikomik"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://keikomik.net"
    }

    deeplink {
        path("/komik/..*")
        path("/chapter/..*")
    }
}
