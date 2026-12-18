import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NNHanman"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        name = "鸟鸟韩漫"
        lang = "zh"
        baseUrl = "https://nnhanman.xyz"
    }

    deeplink {
        path("/comic/..*\\.html")
    }
}
