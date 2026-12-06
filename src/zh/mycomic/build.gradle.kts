import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MyComic"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh"
        baseUrl = "https://mycomic.com"
    }

    deeplink {
        path("/comics/..*")
        path("/cn/comics/..*")
        path("/chapters/..*")
        path("/cn/chapters/..*")
    }
}
