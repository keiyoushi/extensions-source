import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toondex"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://toondex.xyz"
        lang = "en"
    }

    deeplink {
        path("/comics/..*")
    }
}
