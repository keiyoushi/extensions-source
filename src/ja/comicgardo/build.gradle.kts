import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Gardo"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "gigaviewer"

    source {
        lang = "ja"
        baseUrl = "https://comic-gardo.com"
    }
}
