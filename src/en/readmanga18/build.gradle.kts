import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ReadManga18"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "yiimadara"

    source {
        lang = "en"
        baseUrl = "https://readmanga18.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
