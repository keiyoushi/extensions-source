import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mcomics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://www.mcomics.co.kr"
    }

    deeplink {
        host("www.mcomics.co.kr")
        host("mcomics.co.kr")
        path("/webtoonComic/..*")
        path("/cartoon/..*")
    }
}
