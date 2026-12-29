import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CODA"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://coda-cj.jp"
    }
    source {
        lang = "en"
        baseUrl = "https://coda-cj.jp"
    }
    source {
        lang = "zh"
        baseUrl = "https://coda-cj.jp"
    }

    deeplink {
        path("/closed-sp/manga-sp-viewer-..*")
    }
}
