import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KissRaw"
    versionCode = 6
    contentWarning = ContentWarning.MIXED
    pkgName = "ja.rawxz"

    source {
        lang = "ja"
        baseUrl {
            custom("https://kissraw.com")
        }
        id = 7950551186567193810L
    }

    deeplink {
        path("/manga/..*")
    }
}
