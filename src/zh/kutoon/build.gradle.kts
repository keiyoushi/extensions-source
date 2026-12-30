import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kutoon"
    pkgName = "zh.favcomic"
    versionCode = 7
    contentWarning = ContentWarning.MIXED

    source {
        name = "咕咚漫画"
        lang = "zh"
        baseUrl = "https://www.kutoon.com"
    }

    source {
        name = "咕咚漫畫"
        lang = "zh-Hant"
        baseUrl = "https://www.kutoon.com"
    }

    deeplink {
        path("/comic/..*")
        path("/zh-hant/comic/..*")
    }
}

dependencies {
    implementation(project(":lib:i18n"))
}
