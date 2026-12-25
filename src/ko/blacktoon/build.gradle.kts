import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BlackToon"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        name = "블랙툰"
        lang = "ko"
        baseUrl {
            custom("https://001.blacktoon573.com")
        }
    }

    deeplink {
        path("/webtoon/..*")
        path("/webtoons/..*")
    }
}
