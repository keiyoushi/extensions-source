import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaLove"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ru"
        baseUrl = "https://mangalove.ru"
    }

    deeplink {
        path("/manga/..*")
    }
}
