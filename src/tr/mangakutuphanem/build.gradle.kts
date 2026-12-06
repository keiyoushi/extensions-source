import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Kütüphanem"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://mangakutuphanem.com"
        lang = "tr"
    }

    deeplink {
        path("/seri-bilgi/..*")
    }
}
