import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lightsaber Scanlation"
    theme = "zeistmanga"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://lsscanlation.blogspot.com"
        lang = "id"
    }
}
