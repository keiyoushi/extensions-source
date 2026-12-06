import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RawSakura"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "rawspa"

    source {
        lang = "ja"
        baseUrl = "https://rawsakura.org"
    }

    deeplink {
        path("/title/..*")
        path("/reader/..*")
    }
}
