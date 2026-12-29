import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mkzhan"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        name = "漫客栈"
        lang = "zh"
        baseUrl = "https://www.mkzhan.com"
    }

    deeplink {
        host("mkzhan.com")
        host("www.mkzhan.com")
        host("m.mkzhan.com")
        path("/..*")
    }
}
