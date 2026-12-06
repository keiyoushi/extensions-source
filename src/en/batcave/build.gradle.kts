import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BatCave"
    versionCode = 14
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://batcave.biz"
    }

    deeplink {
        path("/..*")
    }
}
