import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiDeck"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://hentaideck.com"
        lang = "en"
    }
}
