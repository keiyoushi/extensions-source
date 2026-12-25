import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DoujinB"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "th"
        baseUrl = "https://doujinb.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
