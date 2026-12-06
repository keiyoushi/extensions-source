import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "J-N Books"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "comiciviewer"

    source {
        lang = "ja"
        baseUrl = "https://comic.j-nbooks.jp"
    }
}
