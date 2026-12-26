import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaShelter"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "uk"
        baseUrl = "https://mangashelter.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
