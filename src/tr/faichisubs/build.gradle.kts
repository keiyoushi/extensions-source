import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FaichiSubs"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://faichisubs.com"
    }

    deeplink {
        host("faichisubs.com")
        host("www.faichisubs.com")
        path("/detay/..*")
        path("/oku/..*")
    }
}
