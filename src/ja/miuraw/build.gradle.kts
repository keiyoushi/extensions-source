import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RawNaver"
    versionCode = 5
    contentWarning = ContentWarning.MIXED
    pkgName = "ja.rawxz"

    source {
        lang = "ja"
        baseUrl {
            custom("https://rawnaver.com")
        }
        id = 7950551186567193810L
    }
}
