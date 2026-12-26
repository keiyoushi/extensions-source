import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HaremManga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zmanga"

    source {
        lang = "th"
        baseUrl = "https://www.haremmanga.net"
    }

    deeplink {
        path("/..*")
    }
}
