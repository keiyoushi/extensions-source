import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MiMi"
    versionCode = 11
    contentWarning = ContentWarning.NSFW

    source {
        lang = "vi"
        baseUrl = "https://mimihentai.moe"
    }

    deeplink {
        path("/manga/..*")
    }
}
