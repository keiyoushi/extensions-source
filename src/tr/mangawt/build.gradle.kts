import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaWT"
    versionCode = 58
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://mangawt.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
