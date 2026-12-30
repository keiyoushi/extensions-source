import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Aedex"
    pkgName = "es.templescanesp"
    versionCode = 80
    contentWarning = ContentWarning.NSFW
    theme = "catharsis"

    source {
        lang = "es"
        baseUrl = "https://aedexnox.com"
    }

    deeplink {
        path("/comic/..*")
    }
}
