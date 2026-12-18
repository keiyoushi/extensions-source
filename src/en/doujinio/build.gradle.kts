import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Doujin.io - J18"
    versionCode = 6
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://doujin.io"
    }

    deeplink {
        path("/manga/..*")
    }
}
