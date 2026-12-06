import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangitto"
    versionCode = 3
    contentWarning = ContentWarning.NSFW // or MIXED, please confirm

    source {
        lang = "tr"
        baseUrl = "https://mangtto.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
