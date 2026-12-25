import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MooToon"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://m.mootoon.co.kr"
    }

    deeplink {
        host("m.mootoon.co.kr")
        host("www.mootoon.co.kr")
        host("mootoon.co.kr")
        path("/comic/moo_list.mg")
        path("/comic/moo_view.mg")
    }
}
