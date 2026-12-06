import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Xiutaku"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://xiutaku.com"
    }

    deeplink {
        host("xiutaku.com")
        path("/.*")
    }
}
