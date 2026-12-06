import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "4PornComic"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://4porncomic.com"
    }

    deeplink {
        path("/comic/..*")
    }
}
