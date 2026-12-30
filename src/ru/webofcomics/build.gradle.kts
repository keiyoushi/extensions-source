import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "WebOfComics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ru"
        baseUrl = "https://webofcomics.top"
    }

    deeplink {
        host("webofcomics.top")
        host("webofcomics.com")
        path("/manga/..*/..*")
        path("/comics/..*/..*")
        path("/acomics/..*")
        path("/readcomics/..*")
    }
}
