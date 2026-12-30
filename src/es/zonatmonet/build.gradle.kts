import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ZonaTMO.net (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zonatmo"

    source {
        lang = "es"
        baseUrl = "https://zonatmo.net"
    }

    deeplink {
        host("zonatmo.net")
        host("www.zonatmo.net")
        path("/manga/..*")
    }
}
