import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BDplus"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "fr"
        baseUrl = "https://bdplus.cc"
    }

    deeplink {
        path("/serie_static/..*")
    }
}
