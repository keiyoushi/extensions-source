import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Colorcito Scan"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://coloresito.site"
    }

    source {
        name = "Colorcito Toons"
        lang = "es"
        baseUrl = "https://colorcitotoons.site"
    }

    deeplink {
        path("/ver/..*")
    }
}
