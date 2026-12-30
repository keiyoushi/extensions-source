import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Safi Çizgi"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://saficizgi.com"
    }

    deeplink {
        host("saficizgi.com")
        host("www.saficizgi.com")
        path("/seri/..*")
        path("/oku/..*/..*")
    }
}
