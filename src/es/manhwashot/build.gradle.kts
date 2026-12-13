import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaShot"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://manhwashot.lat"
        versionId = 2
    }

    deeplink {
        host("manhwashot.lat")
        host("www.manhwashot.lat")
        path("/manga/..*")
        path("/genero/..*")
        path("/explorar/.*")
    }
}
