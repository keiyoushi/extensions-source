import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "H-Comic"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "zh"
        baseUrl = "https://h-comic.com"
    }
}
