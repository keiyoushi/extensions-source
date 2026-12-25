import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Anytoon"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://m.anytoon.co.kr"
    }

    deeplink {
        host("m.anytoon.co.kr")
        host("www.anytoon.co.kr")
        host("anytoon.co.kr")
        path("/webtoon/episode/..*")
        path("/webtoon/view/..*")
    }
}
