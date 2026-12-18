import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Stray Fansub"
    theme = "mangathemesia"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://strayfansub.buzz"
        lang = "tr"
    }
}
