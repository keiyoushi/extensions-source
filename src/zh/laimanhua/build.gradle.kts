import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Laimanhua"
    theme = "qtcms"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        name = "来漫画"
        lang = "zh"
        baseUrl = "https://www.laimanhua88.com"
    }

    deeplink {
        host("m.laimanhua88.com")
        path("/kanmanhua/..*")
    }
}
