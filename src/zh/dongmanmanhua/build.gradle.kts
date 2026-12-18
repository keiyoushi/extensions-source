import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dongman Manhua"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "zh-Hans"
        baseUrl = "https://www.dongmanmanhua.cn"
        id = 4222375517460530289
    }

    deeplink {
        path("/.*/.*/list")
    }
}
