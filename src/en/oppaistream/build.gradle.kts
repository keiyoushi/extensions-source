import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Oppai Stream"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://read.oppai.stream"
    }

    deeplink {
        host("read.oppai.stream")
        path("/manhwa")
        path("/page")
    }
}
