import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yaoi Flix"
    versionCode = 69
    contentWarning = ContentWarning.NSFW

    source {
        lang = "tr"
        baseUrl = "https://yaoiflix.nl"
    }

    deeplink {
        path("/manga/..*")
    }
}
