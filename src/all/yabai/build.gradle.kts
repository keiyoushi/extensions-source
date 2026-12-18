import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yabai"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://yabai.si"
    }
}
