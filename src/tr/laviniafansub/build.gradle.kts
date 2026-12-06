import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lavinia Fansub"
    versionCode = 7
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "tr"
        baseUrl {
            custom("https://laviniafansub.my")
        }
    }
}
