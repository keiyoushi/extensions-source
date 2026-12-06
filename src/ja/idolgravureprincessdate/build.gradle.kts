import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Idol. gravureprincess .date"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "ja"
        baseUrl = "https://idol.gravureprincess.date"
    }
}
