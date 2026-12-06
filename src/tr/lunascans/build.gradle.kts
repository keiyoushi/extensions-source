import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Luna Scans"
    versionCode = 5
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://tuhafscans.com"
    }
}
