import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lelscan.net (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://lelscan.net"
    }

    deeplink {
        path("/..*")
    }
}
