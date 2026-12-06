import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Aquellos Que Traducen Scan"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://aquellosquetraducen.com"
    }

    deeplink {
        path("/obra.html")
        path("/lector.html")
    }
}
