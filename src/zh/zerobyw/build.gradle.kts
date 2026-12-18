import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Zerobyw"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        name = "zero搬运网"
        lang = "zh"
        baseUrl {
            custom("http://www.zerobyw33.com")
        }
    }
}
