import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jjaptoon"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        name = "짭툰"
        lang = "ko"
        baseUrl {
            custom("https://www.jjaptoon011.com")
        }
        versionId = 2
    }

    deeplink {
        host("www.jjaptoon011.com")
        host("jjaptoon011.com")
        path("/comics/..*")
        path("/reader/..*")
    }
}
