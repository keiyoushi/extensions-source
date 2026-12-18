import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LanorTrad"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://lanortrad.com"
    }

    deeplink {
        path("/manga/..*")
        path("/manga.html")
        path("/reader.html")
    }
}
