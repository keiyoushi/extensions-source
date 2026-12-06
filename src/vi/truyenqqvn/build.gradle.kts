import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenQQ VN"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://truyenqq.com.vn"
        lang = "vi"
    }

    deeplink {
        path("/..*/chapter-..*")
        path("/..*")
    }
}
