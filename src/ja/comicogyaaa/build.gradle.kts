import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Ogyaaa"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "gigaviewer"

    source {
        lang = "ja"
        baseUrl = "https://comic-ogyaaa.com"
    }
}
