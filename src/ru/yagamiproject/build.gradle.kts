import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YagamiProject"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ru"
        baseUrl = "https://read.yagami.me"
    }

    deeplink {
        path("/series/..*")
    }
}
