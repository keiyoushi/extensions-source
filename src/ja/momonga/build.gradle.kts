import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MomonGA"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        name = "momon:GA"
        lang = "ja"
        baseUrl = "https://momon-ga.la"
    }
}
