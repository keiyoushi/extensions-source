import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mr. Blue"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://m.mrblue.com"
    }

    deeplink {
        host("m.mrblue.com")
        host("www.mrblue.com")
        host("mrblue.com")
        path("/webtoon/..*")
        path("/comic/..*")
    }

    deeplink {
        host("viewer.mrblue.com")
        path("/comics/..*")
    }
}
