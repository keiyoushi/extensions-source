import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenHentaiz"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyenhentaiz.net")
        }
    }

    deeplink {
        path("/..*\\.html")
    }
}
