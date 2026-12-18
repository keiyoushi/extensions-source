import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Arab Toons"
    versionCode = 58
    contentWarning = ContentWarning.NSFW

    source {
        name = "عرب تونز"
        lang = "ar"
        baseUrl = "https://arabtoons.net"
    }

    deeplink {
        path("/manga/..*")
    }
}
