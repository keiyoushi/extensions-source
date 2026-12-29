import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "WebtoonOku"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://webtoonoku.org"
    }

    deeplink {
        path("/..*")
    }
}
