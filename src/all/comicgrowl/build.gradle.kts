import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Growl"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "comiciviewer"

    source {
        lang = "all"
        baseUrl = "https://comic-growl.com"
    }
}
