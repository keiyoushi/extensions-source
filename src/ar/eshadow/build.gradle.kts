import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EShadow"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://shadowss.net"
        lang = "ar"
    }

    deeplink {
        host("shadowss.net")
        host("www.shadowss.net")
        path("/manga/..*")
        path("/read/..*")
    }
}
