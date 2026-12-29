import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AstreaScans"
    theme = "holytema"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://astreascans.com"
    }

    deeplink {
        host("astreascans.com")
        host("www.astreascans.com")
        path("/manga/.*")
        path("/genre/..*")
        path("/webtoon/.*")
        path("/manhua/.*")
    }
}
