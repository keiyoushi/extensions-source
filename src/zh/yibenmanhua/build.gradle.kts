import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YiBenManhua"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    libVersion = "1.6"

    source {
        name = "YiBenManhua"
        baseUrl = "https://yibenmanhua.com"
        lang = "zh"
    }

    deeplink {
        host("yibenmanhua.com")
        path("/comic/..*")
        path("/chapter/..*")
    }
}
