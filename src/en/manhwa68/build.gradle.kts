import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhwa68"
    versionCode = 3
    contentWarning = ContentWarning.NSFW // or MIXED, please confirm
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://manhwa68.com"
    }
}
