import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ZonaTMO.org (unoriginal)"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://zonatmo.org"
    }

    deeplink {
        host("zonatmo.org")
        host("www.zonatmo.org")
        path("/library/..*")
    }
}
