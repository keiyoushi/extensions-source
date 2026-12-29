import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Raw18"
    versionCode = 18
    contentWarning = ContentWarning.NSFW
    theme = "wpcomics"

    source {
        lang = "ja"
        baseUrl {
            custom("https://raw18.moe")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
