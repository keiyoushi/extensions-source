import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Wanpanman"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        name = "ワンパンマン"
        lang = "ja"
        baseUrl = "http://galaxyheavyblow.web.fc2.com"
    }

    deeplink {
        path("/")
        path("/fc2-imageviewer/")
    }
}
