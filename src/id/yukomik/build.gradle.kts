import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YuKomik"
    theme = "qwikkomik"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl {
            custom("https://v1.yukomik.com")
        }
    }

    deeplink {
        path("/manga/..*")
        path("/manhwa/..*")
        path("/manhua/..*")
        path("/doujinshi/..*")
        path("/eroge/..*")
        path("/webtoon/..*")
        path("/comic/..*")
    }
}
