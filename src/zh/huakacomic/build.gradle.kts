import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Huaka Comic"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        name = "花咔漫畫"
        baseUrl = "https://app.huakacomic.com"
        lang = "zh"
    }

    deeplink {
        path("/..*/comics/..*")
    }
}
