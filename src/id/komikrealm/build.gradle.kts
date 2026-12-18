import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KomikRealm"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://komikrealm.org"
    }

    deeplink {
        path("/manga/..*")
        path("/manhwa/..*")
        path("/manhua/..*")
        path("/doujinshi/..*")
    }
}
