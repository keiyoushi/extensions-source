import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rawdevart.art"
    versionCode = 6
    contentWarning = ContentWarning.MIXED
    theme = "rawspa"

    source {
        lang = "ja"
        baseUrl = "https://rawdevart.art"
    }

    deeplink {
        path("/g/..*")
        path("/read/..*")
    }
}
