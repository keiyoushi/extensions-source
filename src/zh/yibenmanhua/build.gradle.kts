import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YiBenManhua"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        name = "一本漫画"
        lang = "zh"
        baseUrl = "https://www.yibenmanhua.com"
    }

    deeplink {
        host("www.yibenmanhua.com")
        host("yibenmanhua.com")
        path("/comic/id/..*")
        path("/chapter/comic/..*")
    }
}
