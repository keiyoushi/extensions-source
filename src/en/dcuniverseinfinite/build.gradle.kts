import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DC Universe Infinite"
    versionCode = 5
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

    source {
        lang = "en"
        baseUrl = "https://www.dcuniverseinfinite.com"
    }

    deeplink {
        host("www.dcuniverseinfinite.com")
        path("/comics/series/..*")
        path("/comics/book/..*")
    }
}
