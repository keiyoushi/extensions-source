import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Holy Scans"
    theme = "holytema"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "tr"
        baseUrl = "https://holyscans.com.tr"
    }
}
