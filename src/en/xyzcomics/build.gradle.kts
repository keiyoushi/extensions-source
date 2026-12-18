import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "XYZ Comics"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        name = "XYZ Comics"
        lang = "en"
        baseUrl = "https://xyzcomics.com"
    }
}
