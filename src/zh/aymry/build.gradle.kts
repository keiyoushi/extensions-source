import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Aymry"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "艾米漫画"
        lang = "zh"
        baseUrl = "https://www.aymry.com"
    }

    deeplink {
        path("/book/.*")
        path("/chapter/.*")
    }
}
