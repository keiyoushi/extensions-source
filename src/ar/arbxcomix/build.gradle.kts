import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ArbxComix"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "ar"
        baseUrl = "https://arbxcomix.com"
    }
}
