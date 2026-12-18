import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Wurmz"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://wurmz.net"
    }

    deeplink {
        host("wurmz.net")
        host("www.wurmz.net")
        path("/detail/.*")
    }
}
