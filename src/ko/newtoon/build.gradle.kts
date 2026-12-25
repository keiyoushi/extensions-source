import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NewToon (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "뉴툰 (unoriginal)"
        lang = "ko"
        baseUrl {
            custom("https://newtoon336.asia")
        }
    }

    deeplink {
        path("/webtoon/..*")
    }
}
