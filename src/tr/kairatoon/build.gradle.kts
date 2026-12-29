import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kairatoon"
    theme = "kairatoon"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://kairatoon.net"
    }

    deeplink {
        host("kairatoon.net")
        host("www.kairatoon.net")
        host("kairatoon.com")
        host("www.kairatoon.com")
        path("/webtoon/..*")
        path("/tur/..*")
        path("/katalog")
    }
}
