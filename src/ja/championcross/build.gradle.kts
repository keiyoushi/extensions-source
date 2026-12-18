import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Champion Cross"
    pkgName = "ja.mangacross"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "comiciviewer"

    source {
        lang = "ja"
        baseUrl = "https://championcross.jp"
        versionId = 2
    }
}
