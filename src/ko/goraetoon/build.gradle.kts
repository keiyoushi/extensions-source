import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Goraetoon (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "고래툰 (unoriginal)"
        lang = "ko"
        baseUrl {
            custom("https://010.grtoon.com")
        }
    }

    deeplink {
        path("/webtoon/..*")
        path("/webtoons/..*")
    }
}
