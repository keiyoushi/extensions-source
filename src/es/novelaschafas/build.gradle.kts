import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Novelas Chafas"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://novelasmaschafas.blogspot.com"
    }

    deeplink {
        path("/p/..*")
        path("/20..*")
    }
}
