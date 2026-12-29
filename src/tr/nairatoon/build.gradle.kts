import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nairatoon"
    theme = "kairatoon"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "tr"
        baseUrl = "https://nairatoon.com"
    }

    deeplink {
        host("nairatoon.com")
        host("www.nairatoon.com")
        path("/webtoon/..*")
        path("/tur/..*")
        path("/katalog")
    }
}
