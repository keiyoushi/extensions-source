import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Naisho"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://naisho.moe"
    }

    deeplink {
        path("/g")
        path("/g/..*")
        path("/home")
        path("/trending")
    }
}
