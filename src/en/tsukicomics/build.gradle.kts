import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tsuki Comics"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://tsukicomics.com"
    }

    deeplink {
        host("tsukicomics.com")
        host("www.tsukicomics.com")
        path("/series/..*")
    }
}
