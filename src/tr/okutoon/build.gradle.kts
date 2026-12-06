import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OkuToon"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://okutoon.net"
    }

    deeplink {
        host("okutoon.net")
        host("www.okutoon.net")
        host("okutoon.com")
        path("/..*")
    }
}
