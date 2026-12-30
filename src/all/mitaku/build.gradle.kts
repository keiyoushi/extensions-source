import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mitaku"
    versionCode = 6
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://mitaku.net"
    }

    deeplink {
        path("/..*")
    }
}
