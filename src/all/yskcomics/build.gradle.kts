import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YSK Comics"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    listOf("ar", "en").forEach {
        source {
            lang = it
            baseUrl = "https://www.ysk-comics.com"
        }
    }

    deeplink {
        host("www.ysk-comics.com")
        host("ysk-comics.com")
        path("/ar/comic/..*")
        path("/en/comic/..*")
    }
}
