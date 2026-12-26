import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Onvatrad"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://onvatrad.net"
    }

    deeplink {
        path("/..*")
    }
}
