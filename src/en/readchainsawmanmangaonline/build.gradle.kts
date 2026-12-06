import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Read Chainsaw Man Manga Online"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "mangacatalog"

    source {
        lang = "en"
        baseUrl = "https://ww6.readchainsawman.com"
    }
}
