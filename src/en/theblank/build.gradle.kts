import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "The Blank"
    versionCode = 8
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://theblank.net"
        versionId = 3
    }

    deeplink {
        path("/serie/..*")
    }
}
