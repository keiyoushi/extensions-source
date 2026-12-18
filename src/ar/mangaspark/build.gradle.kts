import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaSpark"
    versionCode = 9
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "ar"
        baseUrl = "https://sparkmanga.net"
    }
}
