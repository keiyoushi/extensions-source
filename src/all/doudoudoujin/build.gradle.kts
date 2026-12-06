import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DouDouDoujin"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://doudoudoujin.com"
    }

    deeplink {
        path("/series/..*")
        path("/mangas/..*")
    }
}
