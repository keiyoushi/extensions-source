import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Starz"
    versionCode = 11
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "ar"
        baseUrl = "https://starzmanga.net"
    }
}
