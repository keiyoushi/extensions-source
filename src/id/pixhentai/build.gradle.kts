import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pix Hentai"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "oceanwp"

    source {
        lang = "id"
        baseUrl = "https://pixhentai.com"
    }
}
