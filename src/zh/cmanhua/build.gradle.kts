import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CManhua"
    pkgName = "en.cmanhua"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh"
        baseUrl = "https://cmanhua.com"
        versionId = 2
    }
}
