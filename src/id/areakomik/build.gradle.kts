import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Area Komik"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://areakomik.com"
        lang = "id"
    }

    deeplink {
        path("/series/..*")
        path("/chapter/..*")
    }
}
