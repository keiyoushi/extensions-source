import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TopComicPorno.net"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "es"
        baseUrl = "https://topcomicporno.net"
    }
}
