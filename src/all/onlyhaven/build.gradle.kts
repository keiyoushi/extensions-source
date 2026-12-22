import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OnlyHaven"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://cum.st"
    }

    deeplink {
        path("/creators/..*")
        path("/..*/creators/..*")
    }
}
