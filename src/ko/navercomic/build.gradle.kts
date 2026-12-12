import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Naver Comic"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    deeplink {
        host("comic.naver.com")
        host("m.comic.naver.com")
        path("/.*/list")
    }

    source {
        name = "Naver Webtoon"
        lang = "ko"
        baseUrl = "https://comic.naver.com"
    }

    source {
        name = "Naver Webtoon Best Challenge"
        lang = "ko"
        baseUrl = "https://comic.naver.com"
    }

    source {
        name = "Naver Webtoon Challenge"
        lang = "ko"
        baseUrl = "https://comic.naver.com"
    }
}
