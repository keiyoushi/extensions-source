import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Grast"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://novema.jp"
    }
}
