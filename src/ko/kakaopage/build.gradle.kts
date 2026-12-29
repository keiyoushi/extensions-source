import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KakaoPage"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://page.kakao.com"
    }

    deeplink {
        path("/content/..*")
    }
}
