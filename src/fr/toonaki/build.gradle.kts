import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toonaki"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://toonaki.com"
    }

    deeplink {
        path("/fr/..*")
    }
}
