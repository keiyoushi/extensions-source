import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tailspace"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://tailspace.com"
        lang = "en"
    }

    deeplink {
        path("/c/..*")
    }
}
