import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MyReadingComic"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://myreadingcomic.com"
    }

    deeplink {
        path("/comic/..*")
    }
}
