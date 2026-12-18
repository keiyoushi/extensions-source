import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Seanime"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl {
            custom("http://127.0.0.1:43211")
        }
    }
}
