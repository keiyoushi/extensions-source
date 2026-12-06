import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Minda Fansub"
    theme = "madara"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl {
            custom("https://mindafansub.nl")
        }
        lang = "tr"
    }
}
