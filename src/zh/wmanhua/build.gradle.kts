import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "W Manhua"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "W漫画"
        lang = "zh"
        baseUrl = "https://www.wmanhua.com"
    }

    deeplink {
        path("/comic/..*")
        path("/chapter/..*")
    }
}
