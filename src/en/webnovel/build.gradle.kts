import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "WebNovel"
    versionCode = 15
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://www.webnovel.com"
        id = 4081135203808920563L
    }

    deeplink {
        path("/comic/..*")
    }
}
