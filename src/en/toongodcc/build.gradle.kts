import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ToonGod (Unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://toongod.cc"
    }

    deeplink {
        path("/webtoon/..*")
    }
}
