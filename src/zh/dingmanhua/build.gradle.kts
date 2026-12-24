import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DingManhua"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "顶漫画"
        lang = "zh"
        baseUrl = "https://www.dingmanhua.com"
    }

    deeplink {
        path("/comic/.*")
        path("/chapter/.*")
    }
}
