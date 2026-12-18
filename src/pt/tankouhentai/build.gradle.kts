import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tankou Hentai"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://tankouhentai.com"
    }
}
