import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenTVN"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyentvn.net")
        }
    }

    deeplink {
        path("/..*\\.html")
    }
}
