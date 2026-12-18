import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Raw18"
    versionCode = 17
    contentWarning = ContentWarning.NSFW
    theme = "wpcomics"

    source {
        lang = "ja"
        baseUrl {
            custom("https://raw18.chat")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
