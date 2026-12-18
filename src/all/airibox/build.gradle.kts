import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Airibox"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://airibox.top"
    }

    deeplink {
        path("/..*")
    }
}
