import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "I Roved Out"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://www.irovedout.com"
    }
}
