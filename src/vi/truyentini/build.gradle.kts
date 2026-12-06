import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TruyenTini"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "vi"
        baseUrl {
            custom("https://truyentini.net")
        }
    }
    deeplink {
        path("/truyen/..*")
    }
}
