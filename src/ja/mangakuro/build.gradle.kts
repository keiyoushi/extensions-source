import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaKuro"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://mangakuro.net"
    }

    deeplink {
        path("/manga/..*")
    }
}
