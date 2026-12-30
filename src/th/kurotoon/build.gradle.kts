import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KuroToon"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://kurotoon.com"
        lang = "th"
    }

    deeplink {
        path("/comic/..*")
        path("/read/..*")
    }
}
