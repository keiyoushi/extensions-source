import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaRawJP"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl {
            custom("https://mangarawjp.net")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
