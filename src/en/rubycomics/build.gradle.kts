import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ruby Comics"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://rubycomics.net"
        lang = "en"
    }
}
