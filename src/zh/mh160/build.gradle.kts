import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhua160"
    theme = "qtcms"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        name = "漫画160"
        lang = "zh"
        baseUrl = "https://www.mh160mh.com"
    }

    deeplink {
        host("m.mh160mh.com")
        path("/kanmanhua/..*")
    }
}
