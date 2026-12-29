import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Qtoon"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://m.qtoon.co.kr"
    }

    deeplink {
        host("m.qtoon.co.kr")
        host("www.qtoon.co.kr")
        host("qtoon.co.kr")
        path("/toon/list.mg")
        path("/toon/view.mg")
    }
}
